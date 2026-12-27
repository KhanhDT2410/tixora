package com.tixora.backend;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.jdbc.core.JdbcTemplate;

import com.tixora.backend.dto.request.EventWriteRequest;
import com.tixora.backend.dto.request.ReservationCreateRequest;
import com.tixora.backend.exception.ApiException;
import com.tixora.backend.enums.ReservationStatus;
import com.tixora.backend.service.BookingService;
import com.tixora.backend.service.EventService;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest
@Sql(statements = "TRUNCATE TABLE processed_messages, booking_outbox, tickets, reservations, events")
class BookingConcurrencyPostgresTests {
    @Autowired BookingService booking;
    @Autowired EventService events;
    @Autowired JdbcTemplate jdbc;

    @Test
    void concurrentDifferentUsersCannotOversell() throws Exception {
        String id = event(2);
        runPair(() -> booking.create(new ReservationCreateRequest(id, 2), "first"),
                () -> booking.create(new ReservationCreateRequest(id, 2), "second"));
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(quantity),0) FROM reservations WHERE event_id = ?", Long.class, Long.valueOf(id))).isEqualTo(2);
    }

    @Test
    void concurrentSameUserCannotExceedFour() throws Exception {
        String id = event(10);
        runPair(() -> booking.create(new ReservationCreateRequest(id, 3), "same"),
                () -> booking.create(new ReservationCreateRequest(id, 3), "same"));
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(quantity),0) FROM reservations WHERE event_id = ? AND owner_sub = 'same'", Long.class, Long.valueOf(id))).isEqualTo(3);
    }

    @Test
    void concurrentConfirmationCreatesOneTicketAndOutbox() throws Exception {
        String eventId = event(2);
        UUID id = booking.create(new ReservationCreateRequest(eventId, 1), "owner").id();
        runPair(() -> booking.confirm(id, "owner"), () -> booking.confirm(id, "owner"), 2);
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class, id)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_outbox WHERE reservation_id = ?", Integer.class, id)).isEqualTo(1);
    }

    @Test
    void concurrentCancelAndConfirmHaveOneTerminalWinner() throws Exception {
        String eventId = event(2);
        UUID id = booking.create(new ReservationCreateRequest(eventId, 1), "owner").id();
        runPair(() -> booking.cancel(id, "owner"), () -> booking.confirm(id, "owner"));
        String status = jdbc.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class, id);
        assertThat(status).isIn("CANCELLED", "CONFIRMED");
        int expected = status.equals("CONFIRMED") ? 1 : 0;
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id = ?", Integer.class, id)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_outbox WHERE reservation_id = ?", Integer.class, id)).isEqualTo(expected);
    }

    @Test
    void concurrentCapacityUpdateAndReservationPreserveInventory() throws Exception {
        String id = event(2);
        var replacement = new EventWriteRequest("Concurrency", "Description", "Location",
                Instant.now().plusSeconds(3600).toString(), "100", 1);
        runPair(() -> events.update(Long.parseLong(id), 0, replacement),
                () -> booking.create(new ReservationCreateRequest(id, 2), "owner"));
        int capacity = jdbc.queryForObject("SELECT total_capacity FROM events WHERE id = ?", Integer.class, Long.valueOf(id));
        long held = jdbc.queryForObject("SELECT COALESCE(SUM(quantity), 0) FROM reservations WHERE event_id = ? AND status = 'PENDING'", Long.class, Long.valueOf(id));
        assertThat(capacity).isGreaterThanOrEqualTo(Math.toIntExact(held));
        assertThat((capacity == 1 && held == 0) || (capacity == 2 && held == 2)).isTrue();
    }

    private void runPair(Callable<?> first, Callable<?> second, int expectedSuccesses) throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            Future<Boolean> one = workers.submit(() -> run(first, ready, start));
            Future<Boolean> two = workers.submit(() -> run(second, ready, start));
            ready.await();
            start.countDown();
            assertThat((one.get() ? 1 : 0) + (two.get() ? 1 : 0)).isEqualTo(expectedSuccesses);
        }
    }

    private String event(int capacity) {
        return events.create(new EventWriteRequest("Concurrency", "Description", "Location",
                Instant.now().plusSeconds(3600).toString(), "100", capacity)).id();
    }

    private void runPair(Callable<?> first, Callable<?> second) throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            Future<Boolean> one = workers.submit(() -> run(first, ready, start));
            Future<Boolean> two = workers.submit(() -> run(second, ready, start));
            ready.await();
            start.countDown();
            assertThat((one.get() ? 1 : 0) + (two.get() ? 1 : 0)).isEqualTo(1);
        }
    }

    private boolean run(Callable<?> action, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        try { action.call(); return true; }
        catch (ApiException expected) { return false; }
    }
}

