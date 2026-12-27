package com.tixora.backend;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;

import javax.sql.DataSource;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.tixora.backend.entity.BookingOutbox;
import com.tixora.backend.entity.Event;
import com.tixora.backend.entity.Reservation;
import com.tixora.backend.entity.Ticket;
import com.tixora.backend.enums.ReservationStatus;
import com.tixora.backend.repository.BookingOutboxRepository;
import com.tixora.backend.repository.EventRepository;
import com.tixora.backend.repository.ProcessedMessageRepository;
import com.tixora.backend.repository.ReservationRepository;
import com.tixora.backend.repository.TicketRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("test")
@Sql(statements = "TRUNCATE TABLE processed_messages, booking_outbox, tickets, reservations, events")
@SpringBootTest
class PersistencePostgresTests {
    private static final Instant NOW = Instant.parse("2027-03-20T12:00:00.123456Z");

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private EventRepository events;
    @Autowired
    private ReservationRepository reservations;
    @Autowired
    private TicketRepository tickets;
    @Autowired
    private BookingOutboxRepository outbox;
    @Autowired
    private ProcessedMessageRepository messages;

    @Test
    @Transactional
    void readsLiteralEventNamesAndCalculatesInventoryAtTheSuppliedTime() {
        jdbc.execute("SET LOCAL TIME ZONE 'Asia/Ho_Chi_Minh'");
        Event event = createEvent("Jazz %_\\ live");
        createEvent("Jazz random live");
        long eventId = event.getId();
        assertThat(events.findAllByOrderByStartsAtAscIdAsc(PageRequest.of(0, 1)).hasNext()).isTrue();
        assertThat(events.findByNameContainingIgnoreCaseOrderByStartsAtAscIdAsc("JAZZ %_\\", PageRequest.of(0, 10)))
                .extracting(Event::getId).containsExactly(eventId);
        assertThat(reservations.sumSoldQuantity(eventId)).isZero();
        assertThat(reservations.sumActiveHeldQuantity(eventId, NOW)).isZero();
        assertThat(reservations.sumUserAllocation(eventId, "owner", NOW)).isZero();

        Reservation confirmed = createHold(event, "owner", (short) 2, NOW.minusSeconds(60));
        Reservation active = createHold(event, "owner", (short) 1, NOW.minusSeconds(120));
        Reservation overdue = createHold(event, "owner", (short) 2, NOW.minusSeconds(300));
        createHold(event, "another-owner", (short) 1, NOW.minusSeconds(90));
        jdbc.update("UPDATE reservations SET status = 'CONFIRMED', confirmed_at = created_at WHERE id = ?",
                confirmed.getId());
        entityManager.clear();

        assertThat(events.findById(eventId).orElseThrow().getCreatedAt()).isEqualTo(NOW);
        assertThat(events.findById(eventId).orElseThrow().getTicketPriceVnd())
                .isEqualByComparingTo("9999999999999999999");
        assertThat(reservations.findByIdAndOwnerSub(active.getId(), "owner").orElseThrow().getExpiresAt())
                .isEqualTo(NOW.plusSeconds(180));
        assertThat(reservations.findByIdAndOwnerSub(active.getId(), "another-owner")).isEmpty();
        assertThat(reservations.findById(overdue.getId()).orElseThrow().getStatus()).isEqualTo(ReservationStatus.PENDING);
        assertThat(reservations.sumSoldQuantity(eventId)).isEqualTo(2);
        assertThat(reservations.sumActiveHeldQuantity(eventId, NOW)).isEqualTo(2);
        assertThat(reservations.sumUserAllocation(eventId, "owner", NOW)).isEqualTo(3);
        assertThat(reservations.findExpiredPendingIds(NOW, PageRequest.of(0, 1))).containsExactly(overdue.getId());

        Reservation reloaded = reservations.findById(confirmed.getId()).orElseThrow();
        UUID ticketId = UUID.randomUUID();
        tickets.saveAndFlush(new Ticket(ticketId, reloaded, (short) 1));
        outbox.saveAndFlush(new BookingOutbox(UUID.randomUUID(), reloaded, NOW));
        assertThat(tickets.findPurchasedByOwner("owner")).extracting(Ticket::getId).containsExactly(ticketId);
        assertThat(tickets.findPurchasedByOwner("another-owner")).isEmpty();
        assertThat(tickets.findByReservationIdOrderByOrdinalAsc(confirmed.getId())).hasSize(1);
        assertThat(outbox.findByPublishedAtIsNullOrderByCreatedAtAscMessageIdAsc(PageRequest.of(0, 10))).hasSize(1);

        UUID messageId = UUID.randomUUID();
        assertThat(messages.insertIfAbsent(messageId, NOW)).isEqualTo(1);
        assertThat(messages.insertIfAbsent(messageId, NOW.plusSeconds(1))).isZero();
        assertThat(messages.findById(messageId).orElseThrow().getProcessedAt()).isEqualTo(NOW);
    }

    @Test
    @Transactional
    void enforcesApprovedDatabaseConstraints() {
        Event event = createEvent("Constraints");
        Reservation hold = createHold(event, "owner", (short) 2, NOW);
        String insert = "INSERT INTO tickets VALUES (gen_random_uuid(), ?, 1)";
        assertDatabaseRejects("23514", insert, hold.getId());
        Reservation cancelled = createHold(event, "cancelled", (short) 1, NOW);
        cancelled.cancel(NOW);
        reservations.flush();
        assertDatabaseRejects("23514", insert, cancelled.getId());
        hold.confirm(NOW);
        reservations.flush();
        assertDatabaseRejects("23514", "INSERT INTO tickets VALUES (gen_random_uuid(), ?, 3)", hold.getId());
        assertDatabaseRejects("23514", "UPDATE reservations SET quantity = 1 WHERE id = ?", hold.getId());
        tickets.saveAndFlush(new Ticket(UUID.randomUUID(), hold, (short) 1));
        outbox.saveAndFlush(new BookingOutbox(UUID.randomUUID(), hold, NOW));

        assertDatabaseRejects("23503", "DELETE FROM events WHERE id = ?", event.getId());
        assertDatabaseRejects("23503", "DELETE FROM reservations WHERE id = ?", hold.getId());
        assertDatabaseRejects("23503", "INSERT INTO tickets VALUES (gen_random_uuid(), ?, 1)", UUID.randomUUID());
        assertDatabaseRejects("23505", "INSERT INTO tickets VALUES (gen_random_uuid(), ?, 1)", hold.getId());
        assertDatabaseRejects("23505",
                "INSERT INTO booking_outbox SELECT gen_random_uuid(), reservation_id, created_at, NULL FROM booking_outbox WHERE reservation_id = ?",
                hold.getId());
        assertDatabaseRejects("23514", "UPDATE reservations SET confirmed_at = NULL WHERE id = ?", hold.getId());
        assertDatabaseRejects("23514",
                "UPDATE reservations SET status = 'CANCELLED', cancelled_at = expires_at WHERE id = ?", hold.getId());
        assertDatabaseRejects("23514", "UPDATE reservations SET expires_at = created_at WHERE id = ?", hold.getId());
        assertDatabaseRejects("23514", "UPDATE events SET ticket_price_vnd = 'NaN' WHERE id = ?", event.getId());
        assertDatabaseRejects("22003", "UPDATE events SET ticket_price_vnd = 10000000000000000000 WHERE id = ?",
                event.getId());
        assertThrows(ArithmeticException.class, () -> new Event("Fractional", "Description", "Location",
                NOW.plusSeconds(1), NOW, new BigDecimal("1.1"), 1));
    }

    @Test
    void holdsEventAndReservationRowLocksUntilTheTransactionEnds() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        UUID holdId = transaction.execute(result ->
                createHold(createEvent("Locks"), "owner", (short) 1, NOW).getId());

        transaction.executeWithoutResult(result -> {
            long eventId = reservations.findById(holdId).orElseThrow().getEvent().getId();
            entityManager.clear();
            assertThat(events.findLockedById(eventId)).isPresent();
            assertThat(reservations.findLockedById(holdId)).isPresent();

            assertBlocked("UPDATE events SET total_capacity = total_capacity WHERE id = ?", eventId);
            assertBlocked("UPDATE reservations SET quantity = quantity WHERE id = ?", holdId);
        });
    }

    private Event createEvent(String name) {
        return events.saveAndFlush(new Event(name, "Description", "Location", NOW.plusSeconds(600),
                NOW, new BigDecimal("9999999999999999999"), 10));
    }

    private Reservation createHold(Event event, String owner, short quantity, Instant createdAt) {
        return reservations.saveAndFlush(new Reservation(UUID.randomUUID(), event, owner, quantity,
                new BigDecimal("100"), createdAt, createdAt.plusSeconds(300)));
    }

    private void assertDatabaseRejects(String sqlState, String sql, Object id) {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            var savepoint = connection.setSavepoint();
            try (var statement = connection.prepareStatement(sql)) {
                statement.setObject(1, id);
                SQLException failure = assertThrows(SQLException.class, statement::executeUpdate);
                assertThat(failure.getSQLState()).isEqualTo(sqlState);
            } finally {
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
            }
            return null;
        });
    }

    private void assertBlocked(String sql, Object id) {
        try (Connection contender = dataSource.getConnection()) {
            contender.setAutoCommit(false);
            try (var settings = contender.createStatement();
                 var statement = contender.prepareStatement(sql)) {
                settings.execute("SET LOCAL lock_timeout = '200ms'");
                statement.setObject(1, id);
                SQLException failure = assertThrows(SQLException.class, statement::executeUpdate);
                assertThat(failure.getSQLState()).isEqualTo("55P03");
            } finally {
                contender.rollback();
            }
        } catch (SQLException exception) {
            throw new AssertionError("Could not run lock contention check", exception);
        }
    }
}
