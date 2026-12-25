package com.tixora.backend.dto.response;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

import com.tixora.backend.enums.TicketAvailability;

public record EventDetailResponse(
        @Schema(example = "42") String id,
        String name,
        String description,
        String location,
        Instant startsAt,
        @Schema(example = "350000") String ticketPriceVnd,
        long remainingQuantity,
        TicketAvailability availabilityStatus
) {
}
