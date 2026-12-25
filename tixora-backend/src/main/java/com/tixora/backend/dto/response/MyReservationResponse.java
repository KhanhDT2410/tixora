package com.tixora.backend.dto.response;

import java.time.Instant;
import java.util.UUID;

import com.tixora.backend.enums.ReservationStatus;

public record MyReservationResponse(
        UUID id,
        String eventId,
        String eventName,
        ReservationStatus status,
        int quantity,
        String unitPriceVnd,
        String totalPriceVnd,
        Instant createdAt,
        Instant expiresAt,
        Instant serverTime,
        Instant confirmedAt,
        Instant cancelledAt
) {
}
