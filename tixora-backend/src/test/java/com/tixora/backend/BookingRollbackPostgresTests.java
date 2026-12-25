package com.tixora.backend;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;

import com.tixora.backend.dto.request.EventWriteRequest;
import com.tixora.backend.dto.request.ReservationCreateRequest;
import com.tixora.backend.entity.BookingOutbox;
import com.tixora.backend.repository.BookingOutboxRepository;
import com.tixora.backend.service.BookingService;
import com.tixora.backend.service.EventService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ActiveProfiles("test")
@SpringBootTest
@Sql(statements = "TRUNCATE TABLE processed_messages, booking_outbox, tickets, reservations, events")
class BookingRollbackPostgresTests {
    @Autowired BookingService booking;
    @Autowired EventService events;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean BookingOutboxRepository outbox;

    @Test void outboxFailureRollsBackStatusAndTickets() {
        String eventId = events.create(new EventWriteRequest("Rollback", "Description", "Location",
                Instant.now().plusSeconds(3600).toString(), "100", 3)).id();
        var hold = booking.create(new ReservationCreateRequest(eventId, 2), "owner");
        when(outbox.save(any(BookingOutbox.class))).thenThrow(new IllegalStateException("Simulated outbox failure"));
        assertThrows(IllegalStateException.class, () -> booking.confirm(hold.id(), "owner"));
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class, hold.id())).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id = ?", Integer.class, hold.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_outbox WHERE reservation_id = ?", Integer.class, hold.id())).isZero();
    }
}
