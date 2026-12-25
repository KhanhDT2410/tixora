package com.tixora.backend.dto.response;
import java.time.Instant;
import java.util.UUID;
import com.tixora.backend.enums.ReservationStatus;
public record ReservationResponse(UUID id, String eventId, ReservationStatus status, int quantity,
 String unitPriceVnd, String totalPriceVnd, Instant createdAt, Instant expiresAt, Instant serverTime,
 Instant confirmedAt, Instant cancelledAt) {}
