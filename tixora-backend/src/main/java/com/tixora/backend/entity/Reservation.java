package com.tixora.backend.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import com.tixora.backend.enums.ReservationStatus;

@Entity
@Table(name = "reservations")
public class Reservation {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private Event event;

    @Column(name = "owner_sub", nullable = false, columnDefinition = "text")
    private String ownerSub;

    @Column(nullable = false)
    private Short quantity;

    @Column(name = "unit_price_vnd", nullable = false, precision = 19, scale = 0)
    private BigDecimal unitPriceVnd;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ReservationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    protected Reservation() {
    }

    public Reservation(
            UUID id,
            Event event,
            String ownerSub,
            Short quantity,
            BigDecimal unitPriceVnd,
            Instant createdAt,
            Instant expiresAt
    ) {
        this.id = id;
        this.event = event;
        this.ownerSub = ownerSub;
        this.quantity = quantity;
        this.unitPriceVnd = unitPriceVnd.setScale(0, RoundingMode.UNNECESSARY);
        this.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        this.expiresAt = expiresAt.truncatedTo(ChronoUnit.MICROS);
        this.status = ReservationStatus.PENDING;
    }

    public void confirm(Instant when) {
        status = ReservationStatus.CONFIRMED;
        confirmedAt = when;
    }

    public void cancel(Instant when) {
        status = ReservationStatus.CANCELLED;
        cancelledAt = when;
    }

    public void expire() {
        status = ReservationStatus.EXPIRED;
    }

    public UUID getId() {
        return id;
    }

    public Event getEvent() {
        return event;
    }

    public String getOwnerSub() {
        return ownerSub;
    }

    public Short getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPriceVnd() {
        return unitPriceVnd;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }
}
