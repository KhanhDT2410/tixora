package com.tixora.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Entity
@Table(name = "events")
public class Event {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, length = 2000)
    private String description;

    @Column(nullable = false, length = 255)
    private String location;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "ticket_price_vnd", nullable = false, precision = 19, scale = 0)
    private BigDecimal ticketPriceVnd;

    @Column(name = "total_capacity", nullable = false)
    private Integer totalCapacity;

    @Version
    private long version;

    public long getVersion() {
        return version;
    }

    protected Event() {
    }

    public Event(
            String name,
            String description,
            String location,
            Instant startsAt,
            Instant createdAt,
            BigDecimal ticketPriceVnd,
            Integer totalCapacity
    ) {
        this.name = name;
        this.description = description;
        this.location = location;
        this.startsAt = startsAt.truncatedTo(ChronoUnit.MICROS);
        this.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
        this.ticketPriceVnd = ticketPriceVnd.setScale(0, RoundingMode.UNNECESSARY);
        this.totalCapacity = totalCapacity;
        this.updatedAt = this.createdAt;
    }

    public void updateDetails(
            String name, String description, String location, Instant startsAt,
            BigDecimal ticketPriceVnd, int totalCapacity, Instant updatedAt
    ) {
        this.name = name;
        this.description = description;
        this.location = location;
        this.startsAt = startsAt.truncatedTo(ChronoUnit.MICROS);
        this.ticketPriceVnd = ticketPriceVnd.setScale(0, RoundingMode.UNNECESSARY);
        this.totalCapacity = totalCapacity;
        this.updatedAt = updatedAt.truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getLocation() {
        return location;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public BigDecimal getTicketPriceVnd() {
        return ticketPriceVnd;
    }

    public Integer getTotalCapacity() {
        return totalCapacity;
    }
}
