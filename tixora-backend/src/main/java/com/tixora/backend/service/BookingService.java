package com.tixora.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.tixora.backend.dto.request.ReservationCreateRequest;
import com.tixora.backend.dto.response.CancellationResponse;
import com.tixora.backend.dto.response.MyReservationResponse;
import com.tixora.backend.dto.response.MyReservationsResponse;
import com.tixora.backend.dto.response.MyTicketsResponse;
import com.tixora.backend.dto.response.PaymentConfirmationResponse;
import com.tixora.backend.dto.response.PurchasedTicketResponse;
import com.tixora.backend.dto.response.ReservationResponse;
import com.tixora.backend.entity.BookingOutbox;
import com.tixora.backend.entity.Event;
import com.tixora.backend.entity.Reservation;
import com.tixora.backend.entity.Ticket;
import com.tixora.backend.enums.ReservationStatus;
import com.tixora.backend.exception.ApiErrorCode;
import com.tixora.backend.exception.ApiException;
import com.tixora.backend.repository.BookingOutboxRepository;
import com.tixora.backend.repository.EventRepository;
import com.tixora.backend.repository.ReservationRepository;
import com.tixora.backend.repository.TicketRepository;
import com.tixora.backend.service.PublicEventCache.EventChanged;

@Service
public class BookingService {
    private final EventRepository events;
    private final ReservationRepository reservations;
    private final TicketRepository tickets;
    private final BookingOutboxRepository outbox;
    private final Clock clock;
    private final ApplicationEventPublisher changes;
    private final String lockTimeout;
    private final int reservationSeconds;

    public BookingService(EventRepository events, ReservationRepository reservations, TicketRepository tickets,
            BookingOutboxRepository outbox, Clock clock, ApplicationEventPublisher changes,
            @Value("${tixora.database.lock-timeout-ms}") int lockTimeoutMs,
            @Value("${tixora.booking.reservation-seconds:300}") int reservationSeconds) {
        if (lockTimeoutMs <= 0 || reservationSeconds != 300) {
            throw new IllegalArgumentException("Lock timeout must be positive and reservation duration must be five minutes.");
        }
        this.events = events;
        this.reservations = reservations;
        this.tickets = tickets;
        this.outbox = outbox;
        this.clock = clock;
        this.changes = changes;
        this.lockTimeout = lockTimeoutMs + "ms";
        this.reservationSeconds = reservationSeconds;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResponse create(ReservationCreateRequest request, String owner) {
        long eventId = parseEventId(request.eventId());
        events.setTransactionLockTimeout(lockTimeout);
        Event event = events.findLockedById(eventId).orElseThrow(() -> new ApiException(ApiErrorCode.EVENT_NOT_FOUND));
        Instant now = now();
        if (!event.getStartsAt().isAfter(now)) throw new ApiException(ApiErrorCode.EVENT_STARTED);
        int quantity = request.quantity();
        var inventory = events.findInventory(List.of(eventId), now).getFirst();
        if (inventory.getTotalCapacity() - inventory.getSoldQuantity() - inventory.getHeldQuantity() < quantity)
            throw new ApiException(ApiErrorCode.INSUFFICIENT_INVENTORY);
        if (reservations.sumUserAllocation(eventId, owner, now) + quantity > 4)
            throw new ApiException(ApiErrorCode.TICKET_LIMIT_EXCEEDED);
        Reservation hold = reservations.save(new Reservation(UUID.randomUUID(), event, owner, (short) quantity,
                event.getTicketPriceVnd(), now, now.plusSeconds(reservationSeconds)));
        changes.publishEvent(new EventChanged(eventId));
        return response(hold, now);
    }

    @Transactional(readOnly = true)
    public ReservationResponse detail(UUID id, String owner) {
        Reservation hold = reservations.findByIdAndOwnerSub(id, owner)
                .orElseThrow(() -> new ApiException(ApiErrorCode.RESERVATION_NOT_FOUND));
        return response(hold, now());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CancellationResponse cancel(UUID id, String owner) {
        Reservation hold = lockOwned(id, owner);
        Instant now = now();
        if (hold.getStatus() == ReservationStatus.CANCELLED)
            return new CancellationResponse(id, ReservationStatus.CANCELLED, hold.getCancelledAt());
        if (hold.getStatus() == ReservationStatus.CONFIRMED)
            throw new ApiException(ApiErrorCode.RESERVATION_CONFIRMED);
        if (hold.getStatus() == ReservationStatus.EXPIRED || !now.isBefore(hold.getExpiresAt()))
            throw new ApiException(ApiErrorCode.RESERVATION_EXPIRED);
        hold.cancel(now);
        changes.publishEvent(new EventChanged(hold.getEvent().getId()));
        return new CancellationResponse(id, ReservationStatus.CANCELLED, now);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentConfirmationResponse confirm(UUID id, String owner) {
        Reservation hold = lockOwned(id, owner);
        Instant now = now();
        if (hold.getStatus() == ReservationStatus.CONFIRMED) return confirmation(hold);
        if (hold.getStatus() == ReservationStatus.CANCELLED)
            throw new ApiException(ApiErrorCode.RESERVATION_CANCELLED);
        if (hold.getStatus() == ReservationStatus.EXPIRED || !now.isBefore(hold.getExpiresAt()))
            throw new ApiException(ApiErrorCode.RESERVATION_EXPIRED);
        hold.confirm(now);
        reservations.flush(); // Persist CONFIRMED before the database validates ticket inserts.
        for (short ordinal = 1; ordinal <= hold.getQuantity(); ordinal++)
            tickets.save(new Ticket(UUID.randomUUID(), hold, ordinal));
        outbox.save(new BookingOutbox(UUID.randomUUID(), hold, now));
        tickets.flush();
        outbox.flush();
        changes.publishEvent(new EventChanged(hold.getEvent().getId()));
        return confirmation(hold);
    }

    @Transactional(readOnly = true)
    public MyTicketsResponse myTickets(String owner, int page, int size) {
        var pageable = PageRequest.of(page, size);
        if (pageable.getOffset() > Integer.MAX_VALUE) return new MyTicketsResponse(List.of(), page, size, false);
        var slice = tickets.findPurchasedByOwner(owner, pageable);
        var items = slice.getContent().stream().map(ticket -> {
            Reservation hold = ticket.getReservation();
            Event event = hold.getEvent();
            return new PurchasedTicketResponse(ticket.getId(), hold.getId(), hold.getConfirmedAt(),
                    hold.getUnitPriceVnd().toPlainString(), new PurchasedTicketResponse.EventInfo(
                    event.getId().toString(), event.getName(), event.getStartsAt(), event.getLocation()));
        }).toList();
        return new MyTicketsResponse(items, page, size, slice.hasNext());
    }

    @Transactional(readOnly = true)
    public MyReservationsResponse myReservations(String owner, int page, int size) {
        Instant now = now();
        var pageable = PageRequest.of(page, size);
        if (pageable.getOffset() > Integer.MAX_VALUE) return new MyReservationsResponse(List.of(), page, size, false);
        var slice = reservations.findByOwnerSubOrderByCreatedAtDescIdDesc(owner, pageable);
        var items = slice.getContent().stream()
                .map(hold -> {
                    ReservationStatus status = hold.getStatus() == ReservationStatus.PENDING
                            && !now.isBefore(hold.getExpiresAt())
                                    ? ReservationStatus.EXPIRED
                                    : hold.getStatus();
                    return new MyReservationResponse(hold.getId(), hold.getEvent().getId().toString(),
                            hold.getEvent().getName(), status, hold.getQuantity(),
                            hold.getUnitPriceVnd().toPlainString(),
                            hold.getUnitPriceVnd().multiply(java.math.BigDecimal.valueOf(hold.getQuantity())).toPlainString(),
                            hold.getCreatedAt(), hold.getExpiresAt(), now, hold.getConfirmedAt(), hold.getCancelledAt());
                }).toList();
        return new MyReservationsResponse(items, page, size, slice.hasNext());
    }

    @Transactional(readOnly = true)
    public List<UUID> expiredCandidates(int batchSize) {
        return reservations.findExpiredPendingIds(now(), PageRequest.of(0, batchSize));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void expireCandidate(UUID id) {
        Long eventId = reservations.findEventId(id).orElse(null);
        if (eventId == null) return;
        events.setTransactionLockTimeout(lockTimeout);
        if (events.findLockedById(eventId).isEmpty()) return;
        Reservation hold = reservations.findLockedById(id).orElse(null);
        if (hold == null || !hold.getEvent().getId().equals(eventId)) return;
        Instant now = now();
        if (hold.getStatus() == ReservationStatus.PENDING && !now.isBefore(hold.getExpiresAt())) {
            hold.expire();
            changes.publishEvent(new EventChanged(eventId));
        }
    }

    private Reservation lockOwned(UUID id, String owner) {
        Long eventId = reservations.findEventId(id)
                .orElseThrow(() -> new ApiException(ApiErrorCode.RESERVATION_NOT_FOUND));
        events.setTransactionLockTimeout(lockTimeout);
        events.findLockedById(eventId).orElseThrow(() -> new ApiException(ApiErrorCode.RESERVATION_NOT_FOUND));
        Reservation hold = reservations.findLockedById(id)
                .orElseThrow(() -> new ApiException(ApiErrorCode.RESERVATION_NOT_FOUND));
        if (!hold.getEvent().getId().equals(eventId) || !hold.getOwnerSub().equals(owner))
            throw new ApiException(ApiErrorCode.RESERVATION_NOT_FOUND);
        return hold;
    }

    private PaymentConfirmationResponse confirmation(Reservation hold) {
        List<UUID> ids = tickets.findByReservationIdOrderByOrdinalAsc(hold.getId()).stream().map(Ticket::getId).toList();
        return new PaymentConfirmationResponse(hold.getId(), hold.getEvent().getId().toString(),
                ReservationStatus.CONFIRMED, hold.getQuantity(), hold.getUnitPriceVnd().toPlainString(),
                hold.getUnitPriceVnd().multiply(java.math.BigDecimal.valueOf(hold.getQuantity())).toPlainString(),
                hold.getConfirmedAt(), ids);
    }

    private ReservationResponse response(Reservation hold, Instant now) {
        ReservationStatus effective = hold.getStatus() == ReservationStatus.PENDING && !now.isBefore(hold.getExpiresAt())
                ? ReservationStatus.EXPIRED : hold.getStatus();
        return new ReservationResponse(hold.getId(), hold.getEvent().getId().toString(), effective,
                hold.getQuantity(), hold.getUnitPriceVnd().toPlainString(),
                hold.getUnitPriceVnd().multiply(java.math.BigDecimal.valueOf(hold.getQuantity())).toPlainString(),
                hold.getCreatedAt(), hold.getExpiresAt(), now, hold.getConfirmedAt(), hold.getCancelledAt());
    }

    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }

    private long parseEventId(String id) {
        try {
            long parsed = Long.parseLong(id);
            if (parsed > 0) return parsed;
        } catch (NumberFormatException ignored) { }
        throw ApiException.invalidField("eventId", "Event ID must be a positive 64-bit decimal string.");
    }
}
