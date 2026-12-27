package com.tixora.backend.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.tixora.backend.dto.response.EventDetailResponse;
import com.tixora.backend.dto.response.EventPageResponse;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Service
public class PublicEventCache {
    private static final Logger log = LoggerFactory.getLogger(PublicEventCache.class);
    private static final String LIST = "tixora:v2:eventList::";
    private static final String DETAIL = "tixora:v2:eventDetail::";
    private final EventService events;
    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Duration ttl;
    // The application runs in one JVM. Each committed change fences older cache fills.
    private final AtomicLong generation = new AtomicLong();

    public PublicEventCache(EventService events, StringRedisTemplate redis, JsonMapper json,
            @Value("${tixora.cache.ttl-seconds:30}") int ttlSeconds) {
        if (ttlSeconds < 1 || ttlSeconds > 30) {
            throw new IllegalArgumentException("Public event cache TTL must be between 1 and 30 seconds.");
        }
        this.events = events;
        this.redis = redis;
        this.json = json;
        this.ttl = Duration.ofSeconds(ttlSeconds);
    }

    public EventPageResponse list(String query, int page, int size) {
        String search = query == null ? "" : query.strip();
        if (search.length() > 200) return events.list(search, page, size);
        // Preserve PostgreSQL's case-folding semantics by retaining the search text's case.
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(search.getBytes(StandardCharsets.UTF_8));
        return read(LIST + encoded + ":" + page + ":" + size, EventPageResponse.class,
                () -> events.list(search, page, size));
    }

    public EventDetailResponse detail(long eventId) {
        return read(DETAIL + eventId, EventDetailResponse.class, () -> events.detail(eventId));
    }

    private <T> T read(String key, Class<T> type, Supplier<T> load) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) return load.get();
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                T result = json.readValue(cached, type);
                if (result != null) return result;
            }
        } catch (DataAccessException | JacksonException failure) {
            log.debug("Public event cache read failed: {}", failure.getClass().getSimpleName());
        }

        long before = generation.get();
        T result = load.get();
        if (generation.get() != before) return result;
        try {
            redis.opsForValue().set(key, json.writeValueAsString(result), ttl);
            // A commit can also race with the Redis write itself.
            if (generation.get() != before) redis.unlink(key);
        } catch (DataAccessException | JacksonException failure) {
            log.debug("Public event cache write failed: {}", failure.getClass().getSimpleName());
        }
        return result;
    }

    @TransactionalEventListener
    public void invalidate(EventChanged change) {
        generation.incrementAndGet();
        try {
            redis.unlink(DETAIL + change.eventId());
            try (var cursor = redis.scan(ScanOptions.scanOptions().match(LIST + "*").count(100).build())) {
                var keys = new ArrayList<String>(100);
                while (cursor.hasNext()) {
                    keys.add(cursor.next());
                    if (keys.size() == 100) {
                        redis.unlink(keys);
                        keys.clear();
                    }
                }
                if (!keys.isEmpty()) redis.unlink(keys);
            }
        } catch (DataAccessException failure) {
            log.warn("Could not invalidate the public event cache for event {}: {}",
                    change.eventId(), failure.getClass().getSimpleName());
        }
    }

    public record EventChanged(long eventId) {}
}
