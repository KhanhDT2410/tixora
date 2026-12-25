package com.tixora.backend.dto.response;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

import com.tixora.backend.enums.TicketAvailability;

public record EventSummaryResponse(
        @Schema(example = "42") String id,
        @Schema(example = "Saigon Jazz Night") String name,
        String location,
        @Schema(example = "2027-03-20T12:00:00Z") Instant startsAt,
        @Schema(example = "350000") String ticketPriceVnd,
        long remainingQuantity,
        TicketAvailability availabilityStatus
) {
}
