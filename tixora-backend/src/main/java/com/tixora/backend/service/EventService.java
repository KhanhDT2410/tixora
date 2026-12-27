package com.tixora.backend.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.tixora.backend.dto.request.EventWriteRequest;
import com.tixora.backend.dto.response.AdminEventPageResponse;
import com.tixora.backend.dto.response.AdminEventResponse;
import com.tixora.backend.dto.response.EventDetailResponse;
import com.tixora.backend.dto.response.EventPageResponse;
import com.tixora.backend.dto.response.EventSummaryResponse;
import com.tixora.backend.dto.response.InventoryResponse;
import com.tixora.backend.entity.Event;
import com.tixora.backend.enums.TicketAvailability;
import com.tixora.backend.exception.ApiErrorCode;
import com.tixora.backend.exception.ApiException;
import com.tixora.backend.repository.EventRepository;
import com.tixora.backend.repository.EventRepository.InventoryTotals;
import com.tixora.backend.service.PublicEventCache.EventChanged;

@Service
public class EventService {
    private final EventRepository events;
    private final Clock clock;
    private final ApplicationEventPublisher changes;
    private final String lockTimeout;

    public EventService(EventRepository events, Clock clock, ApplicationEventPublisher changes,
            @Value("${tixora.database.lock-timeout-ms}") int lockTimeoutMs) {
        if (lockTimeoutMs <= 0) {
            throw new IllegalArgumentException("Database lock timeout must be positive.");
        }
        this.events = events;
        this.clock = clock;
        this.changes = changes;
        this.lockTimeout = lockTimeoutMs + "ms";
    }

    @Transactional(readOnly = true)
    public EventPageResponse list(String query, int page, int size) {
        String search = query == null ? "" : query.strip();
        validateSearch(search);
        PageRequest pageable = PageRequest.of(page, size);
        if (pageable.getOffset() > Integer.MAX_VALUE && pageable.getOffset() >= events.count()) {
            return new EventPageResponse(List.of(), page, size, false);
        }
        var slice = search.isEmpty()
                ? events.findAllByOrderByStartsAtAscIdAsc(pageable)
                : events.findByNameContainingIgnoreCaseOrderByStartsAtAscIdAsc(search, pageable);
        if (slice.isEmpty()) {
            return new EventPageResponse(List.of(), page, size, false);
        }
        var totals = events.findInventory(slice.getContent().stream().map(Event::getId).toList(), serverTime())
                .stream().collect(Collectors.toMap(InventoryTotals::getEventId, Function.identity()));
        var items = slice.getContent().stream().map(event -> new EventSummaryResponse(
                event.getId().toString(), event.getName(), event.getLocation(), event.getStartsAt(),
                event.getTicketPriceVnd().toPlainString(), remaining(totals.get(event.getId())),
                availability(totals.get(event.getId()))
        )).toList();
        return new EventPageResponse(items, page, size, slice.hasNext());
    }

    @Transactional(readOnly = true)
    public EventDetailResponse detail(long eventId) {
        Event event = findEvent(eventId);
        InventoryTotals inventory = inventoryAt(eventId, serverTime());
        return new EventDetailResponse(event.getId().toString(), event.getName(), event.getDescription(),
                event.getLocation(), event.getStartsAt(), event.getTicketPriceVnd().toPlainString(),
                remaining(inventory), availability(inventory));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminEventPageResponse adminList(String query, int page, int size) {
        String search = query == null ? "" : query.strip();
        validateSearch(search);
        Instant now = serverTime();
        PageRequest pageable = PageRequest.of(page, size);
        if (pageable.getOffset() > Integer.MAX_VALUE && pageable.getOffset() >= events.count()) {
            return new AdminEventPageResponse(List.of(), page, size, false);
        }
        var slice = search.isEmpty()
                ? events.findAllByOrderByStartsAtAscIdAsc(pageable)
                : events.findByNameContainingIgnoreCaseOrderByStartsAtAscIdAsc(search, pageable);
        if (slice.isEmpty()) {
            return new AdminEventPageResponse(List.of(), page, size, false);
        }
        var totals = events.findInventory(slice.getContent().stream().map(Event::getId).toList(), now)
                .stream().collect(Collectors.toMap(InventoryTotals::getEventId, Function.identity()));
        var items = slice.getContent().stream().map(event -> {
            InventoryTotals inventory = totals.get(event.getId());
            return adminResponse(event, inventory.getTotalCapacity(),
                    inventory.getSoldQuantity(), inventory.getHeldQuantity());
        }).toList();
        return new AdminEventPageResponse(items, page, size, slice.hasNext());
    }

    @Transactional(readOnly = true)
    public AdminEventResponse adminDetail(long eventId) {
        Event event = findEvent(eventId);
        InventoryTotals inventory = inventoryAt(eventId, serverTime());
        return adminResponse(event, inventory.getTotalCapacity(), inventory.getSoldQuantity(), inventory.getHeldQuantity());
    }

    @Transactional(readOnly = true)
    public InventoryResponse inventory(long eventId) {
        InventoryTotals inventory = inventoryAt(eventId, serverTime());
        return new InventoryResponse(Long.toString(eventId), inventory.getTotalCapacity(),
                inventory.getSoldQuantity(), inventory.getHeldQuantity(), remaining(inventory));
    }

    @Transactional
    public AdminEventResponse create(EventWriteRequest request) {
        Instant startsAt = parseStart(request);
        Instant now = serverTime();
        if (!startsAt.isAfter(now)) {
            throw ApiException.invalidField("startsAt", "Start time must be in the future.");
        }
        Event event = events.save(new Event(request.name(), request.description(), request.location(),
                startsAt, now, price(request), request.totalCapacity()));
        changes.publishEvent(new EventChanged(event.getId()));
        return adminResponse(event, event.getTotalCapacity(), 0, 0);
    }

    @Transactional
    public AdminEventResponse update(long eventId, long version, EventWriteRequest request) {
        Instant startsAt = parseStart(request).truncatedTo(ChronoUnit.MICROS);
        events.setTransactionLockTimeout(lockTimeout);
        Event event = events.findLockedById(eventId).orElseThrow(() -> new ApiException(ApiErrorCode.EVENT_NOT_FOUND));
        if (event.getVersion() != version) {
            throw new ApiException(ApiErrorCode.EVENT_VERSION_CONFLICT);
        }
        Instant now = serverTime();
        Instant currentStart = event.getStartsAt().truncatedTo(ChronoUnit.MICROS);
        if (!startsAt.equals(currentStart)) {
            if (!currentStart.isAfter(now)) {
                throw ApiException.invalidField("startsAt",
                        "Start time cannot be changed after the event has started.");
            }
            if (!startsAt.isAfter(now)) {
                throw ApiException.invalidField("startsAt", "Start time must be in the future.");
            }
        }
        InventoryTotals inventory = inventoryAt(eventId, now);
        long sold = inventory.getSoldQuantity();
        long held = inventory.getHeldQuantity();
        if (request.totalCapacity() < sold + held) {
            throw new ApiException(ApiErrorCode.CAPACITY_BELOW_ALLOCATED);
        }
        event.updateDetails(request.name(), request.description(), request.location(), startsAt,
                price(request), request.totalCapacity(), now);
        events.flush(); // Include the new JPA version in the response.
        changes.publishEvent(new EventChanged(eventId));
        return adminResponse(event, event.getTotalCapacity(), sold, held);
    }

    private static void validateSearch(String search) {
        if (search.indexOf(0) >= 0) {
            throw ApiException.invalidField("q", "Search text cannot contain NUL characters.");
        }
        if (search.length() > 200) {
            throw ApiException.invalidField("q", "Search text must not exceed 200 characters.");
        }
    }

    private Event findEvent(long eventId) {
        return events.findById(eventId).orElseThrow(() -> new ApiException(ApiErrorCode.EVENT_NOT_FOUND));
    }

    private InventoryTotals inventoryAt(long eventId, Instant now) {
        return events.findInventory(List.of(eventId), now).stream().findFirst()
                .orElseThrow(() -> new ApiException(ApiErrorCode.EVENT_NOT_FOUND));
    }

    private static AdminEventResponse adminResponse(Event event, int capacity, long sold, long held) {
        return new AdminEventResponse(event.getId().toString(), event.getVersion(), event.getName(), event.getDescription(),
                event.getLocation(), event.getStartsAt(), event.getTicketPriceVnd().toPlainString(),
                capacity, sold, held, capacity - sold - held);
    }

    private static long remaining(InventoryTotals inventory) {
        return inventory.getTotalCapacity() - inventory.getSoldQuantity() - inventory.getHeldQuantity();
    }

    private static TicketAvailability availability(InventoryTotals inventory) {
        if (remaining(inventory) > 0) return TicketAvailability.AVAILABLE;
        return inventory.getHeldQuantity() > 0
                ? TicketAvailability.TEMPORARILY_UNAVAILABLE
                : TicketAvailability.SOLD_OUT;
    }

    private Instant serverTime() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static BigDecimal price(EventWriteRequest request) {
        return new BigDecimal(request.ticketPriceVnd());
    }

    private static Instant parseStart(EventWriteRequest request) {
        try {
            return request.startInstant();
        } catch (DateTimeParseException exception) {
            throw ApiException.invalidField("startsAt", "Start time must be a valid ISO 8601 UTC timestamp.");
        }
    }
}
