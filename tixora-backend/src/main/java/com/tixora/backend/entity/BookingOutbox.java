package com.tixora.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(name = "booking_outbox")
public class BookingOutbox {
    @Id
    @Column(name = "message_id")
    private UUID messageId;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reservation_id", nullable = false, unique = true)
    private Reservation reservation;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected BookingOutbox() {
    }

    public BookingOutbox(UUID messageId, Reservation reservation, Instant createdAt) {
        this.messageId = messageId;
        this.reservation = reservation;
        this.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
    }

    public UUID getMessageId() {
        return messageId;
    }

    public Reservation getReservation() {
        return reservation;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
