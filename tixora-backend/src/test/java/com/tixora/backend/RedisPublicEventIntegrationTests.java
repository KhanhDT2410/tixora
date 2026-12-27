package com.tixora.backend;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import com.tixora.backend.dto.request.EventWriteRequest;
import com.tixora.backend.dto.request.ReservationCreateRequest;
import com.tixora.backend.exception.ApiException;
import com.tixora.backend.service.BookingService;
import com.tixora.backend.service.EventService;
import com.tixora.backend.service.PublicEventCache;

import static com.tixora.backend.IntegrationServices.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@SpringBootTest(properties = "tixora.cache.ttl-seconds=3")
class RedisPublicEventIntegrationTests {
    private static final String LIST = "tixora:v2:eventList::";
    private static final String DETAIL = "tixora:v2:eventDetail::";
    @Autowired EventService events;
    @Autowired PublicEventCache cache;
    @Autowired BookingService booking;
    @Autowired StringRedisTemplate redis;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transaction;

    @Test
    void cachesJsonWithIndependentSearchAndPageKeysAndBoundedTtl() throws Exception {
        String prefix = UUID.randomUUID().toString();
        String first = create(prefix + " Jazz", 3);
        String second = create(prefix + " Rock", 3);
        assertThat(cache.detail(Long.parseLong(first)).id()).isEqualTo(first);
        assertThat(redis.opsForValue().get(DETAIL + first)).contains("\"id\":\"" + first + "\"");
        assertThat(redis.getExpire(DETAIL + first, TimeUnit.MILLISECONDS)).isPositive().isLessThanOrEqualTo(3000);
        assertThat(cache.list(prefix, 0, 1).items().getFirst().id()).isEqualTo(first);
        assertThat(cache.list(prefix, 1, 1).items().getFirst().id()).isEqualTo(second);
        assertThat(cache.list(prefix + " Rock", 0, 1).items().getFirst().id()).isEqualTo(second);
        assertThat(cache.list(prefix, 0, 2).items()).hasSize(2);
        assertThat(redis.keys(LIST + "*")).hasSize(4);
        eventually(Duration.ofSeconds(5), () -> assertThat(redis.hasKey(DETAIL + first)).isFalse());
    }

    @Test
    void commitsInvalidateEventAndListVariantsButRollbackKeepsThem() {
        String name = "Integration " + UUID.randomUUID();
        String id = create(name, 3);
        long eventId = Long.parseLong(id);
        warm(eventId, name, 3);
        String unrelated = create("Other " + UUID.randomUUID(), 2);
        cache.detail(Long.parseLong(unrelated));
        warm(eventId, name, 3);

        transaction.executeWithoutResult(status -> {
            events.update(eventId, 0, event(name + " rolled back", 5));
            status.setRollbackOnly();
        });
        assertThat(redis.hasKey(DETAIL + id)).isTrue();
        assertThat(redis.keys(LIST + "*")).hasSize(1);
        assertThat(cache.detail(eventId).name()).isEqualTo(name);

        transaction.executeWithoutResult(status -> {
            events.update(eventId, 0, event(name + " changed", 4));
            assertThat(redis.hasKey(DETAIL + id)).isTrue();
            assertThat(redis.keys(LIST + "*")).hasSize(1);
        });
        assertEvicted(eventId);
        assertThat(redis.hasKey(DETAIL + unrelated)).isTrue();
        assertThat(cache.list(name + " changed", 0, 5).items().getFirst().id()).isEqualTo(id);
        create(name + " new", 2);
        assertThat(redis.keys(LIST + "*")).isEmpty();
    }

    @Test
    void evictsOnReservationCreationCancellationConfirmationAndExpiry() {
        String name = "Inventory " + UUID.randomUUID();
        String id = create(name, 4);
        long eventId = Long.parseLong(id);
        warm(eventId, name, 4);
        var cancelled = booking.create(new ReservationCreateRequest(id, 1), "owner");
        assertEvicted(eventId);
        warm(eventId, name, 3);
        booking.cancel(cancelled.id(), "owner");
        assertEvicted(eventId);
        warm(eventId, name, 4);
        var paid = booking.create(new ReservationCreateRequest(id, 1), "owner");
        warm(eventId, name, 3);
        booking.confirm(paid.id(), "owner");
        assertEvicted(eventId);
        warm(eventId, name, 3);
        var expired = booking.create(new ReservationCreateRequest(id, 1), "owner");
        warm(eventId, name, 2);
        jdbc.update("""
                UPDATE reservations
                SET created_at = now() - interval '301 seconds', expires_at = now() - interval '1 second'
                WHERE id = ?
                """, expired.id());
        booking.expireCandidate(expired.id());
        assertEvicted(eventId);
        warm(eventId, name, 3);
        assertThat(cache.detail(eventId).availabilityStatus().name()).isEqualTo("AVAILABLE");
    }

    @Test
    void staleCachedInventoryCannotAllowOverselling() {
        String name = "Stale " + UUID.randomUUID();
        long eventId = Long.parseLong(create(name, 2));
        warm(eventId, name, 2);
        jdbc.update("UPDATE events SET total_capacity = 1 WHERE id = ?", eventId);
        assertThat(cache.detail(eventId).remainingQuantity()).isEqualTo(2);
        assertThatThrownBy(() -> booking.create(new ReservationCreateRequest(Long.toString(eventId), 2), "owner"))
                .isInstanceOf(ApiException.class)
                .satisfies(failure -> assertThat(((ApiException) failure).code().name()).isEqualTo("INSUFFICIENT_INVENTORY"));
        assertThat(events.inventory(eventId).remainingQuantity()).isEqualTo(1);
    }

    @Test
    void readsAndBookingsContinueDuringRealRedisOutage() throws Exception {
        String name = "Offline " + UUID.randomUUID();
        String id = create(name, 1);
        long eventId = Long.parseLong(id);
        var hold = booking.create(new ReservationCreateRequest(id, 1), "owner");
        IntegrationServices.docker("stop", "TIXORA_TEST_REDIS_CONTAINER", "tixora-test-redis-");
        try {
            assertThat(cache.list(name, 0, 10).items().getFirst().id()).isEqualTo(id);
            assertThat(cache.detail(eventId).remainingQuantity()).isZero();
            assertThat(cache.detail(eventId).availabilityStatus().name()).isEqualTo("TEMPORARILY_UNAVAILABLE");
            jdbc.update("""
                    UPDATE reservations
                    SET created_at = now() - interval '301 seconds', expires_at = now() - interval '1 second'
                    WHERE id = ?
                    """, hold.id());
            booking.expireCandidate(hold.id());
            assertThat(cache.detail(eventId).remainingQuantity()).isEqualTo(1);
            assertThat(cache.detail(eventId).availabilityStatus().name()).isEqualTo("AVAILABLE");
        } finally {
            IntegrationServices.docker("start", "TIXORA_TEST_REDIS_CONTAINER", "tixora-test-redis-");
        }
        eventually(Duration.ofSeconds(10), () ->
                assertThat(redis.execute((RedisCallback<String>) connection -> connection.ping())).isEqualTo("PONG"));
    }

    private void warm(long id, String name, long remaining) {
        assertThat(cache.detail(id).remainingQuantity()).isEqualTo(remaining);
        assertThat(cache.list(name, 0, 5).items().stream().map(item -> item.id()).toList())
                .contains(Long.toString(id));
    }

    private void assertEvicted(long eventId) {
        assertThat(redis.hasKey(DETAIL + eventId)).isFalse();
        assertThat(redis.keys(LIST + "*")).isEmpty();
    }

    private String create(String name, int capacity) {
        return events.create(event(name, capacity)).id();
    }

    private EventWriteRequest event(String name, int capacity) {
        return new EventWriteRequest(name, "Description", "Location",
                Instant.now().plusSeconds(3600).toString(), "100", capacity);
    }
}
