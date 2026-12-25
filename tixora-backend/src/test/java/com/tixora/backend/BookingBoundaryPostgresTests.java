package com.tixora.backend;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;

import com.tixora.backend.dto.request.EventWriteRequest;
import com.tixora.backend.dto.request.ReservationCreateRequest;
import com.tixora.backend.enums.ReservationStatus;
import com.tixora.backend.exception.ApiErrorCode;
import com.tixora.backend.exception.ApiException;
import com.tixora.backend.service.BookingService;
import com.tixora.backend.service.EventService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("test")
@DirtiesContext
@SpringBootTest
@Import(BookingBoundaryPostgresTests.ClockConfiguration.class)
@Sql(statements = "TRUNCATE TABLE processed_messages, booking_outbox, tickets, reservations, events")
class BookingBoundaryPostgresTests {
    static final Instant BASE = Instant.parse("2027-02-20T12:00:00.123456Z");
    @Autowired MutableClock clock;
    @Autowired BookingService booking;
    @Autowired EventService events;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void reset() { clock.set(BASE); }

    @Test void expirationIsExactAndGetDoesNotMutate() {
        String eventId = event();
        var hold = booking.create(new ReservationCreateRequest(eventId, 2), "owner");
        assertThat(hold.expiresAt()).isEqualTo(BASE.plusSeconds(300));
        clock.set(hold.expiresAt().minusNanos(1000));
        assertThat(booking.detail(hold.id(), "owner").status()).isEqualTo(ReservationStatus.PENDING);
        clock.set(hold.expiresAt());
        assertThat(booking.detail(hold.id(), "owner").status()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class, hold.id())).isEqualTo("PENDING");
        assertCode(ApiErrorCode.RESERVATION_EXPIRED, () -> booking.confirm(hold.id(), "owner"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id = ?", Integer.class, hold.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_outbox WHERE reservation_id = ?", Integer.class, hold.id())).isZero();
        booking.expireCandidate(hold.id());
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class, hold.id())).isEqualTo("EXPIRED");
    }

    @Test void schedulerRechecksStateAndCancellationReplays() {
        String eventId = event();
        var hold = booking.create(new ReservationCreateRequest(eventId, 1), "owner");
        var candidates = booking.expiredCandidates(100);
        assertThat(candidates).doesNotContain(hold.id());
        var first = booking.cancel(hold.id(), "owner");
        assertThat(booking.cancel(hold.id(), "owner")).isEqualTo(first);
        clock.set(hold.expiresAt());
        booking.expireCandidate(hold.id());
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class, hold.id())).isEqualTo("CANCELLED");
        assertCode(ApiErrorCode.RESERVATION_CANCELLED, () -> booking.confirm(hold.id(), "owner"));
    }

    @Test void confirmationCanReplayAfterDeadlineAndCannotBeCancelled() {
        String eventId = event();
        var hold = booking.create(new ReservationCreateRequest(eventId, 2), "owner");
        var confirmed = booking.confirm(hold.id(), "owner");
        clock.set(hold.expiresAt().plusSeconds(1));
        assertThat(booking.confirm(hold.id(), "owner")).isEqualTo(confirmed);
        booking.expireCandidate(hold.id());
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class, hold.id())).isEqualTo("CONFIRMED");
        assertCode(ApiErrorCode.RESERVATION_CONFIRMED, () -> booking.cancel(hold.id(), "owner"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id = ?", Integer.class, hold.id())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_outbox WHERE reservation_id = ?", Integer.class, hold.id())).isEqualTo(1);
    }

    private String event() {
        return events.create(new EventWriteRequest("Boundary", "Description", "Location",
                BASE.plusSeconds(3600).toString(), "100", 10)).id();
    }

    private void assertCode(ApiErrorCode code, Runnable action) {
        assertThat(assertThrows(ApiException.class, action::run).code()).isEqualTo(code);
    }

    @TestConfiguration static class ClockConfiguration {
        @Bean @Primary MutableClock testClock() { return new MutableClock(); }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current = new AtomicReference<>(BASE);
        void set(Instant time) { current.set(time); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return current.get(); }
    }
}
