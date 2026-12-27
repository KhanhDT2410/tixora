package com.tixora.backend.dto.response;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

public record AdminEventResponse(
        @Schema(example = "42") String id,
        long version,
        String name,
        String description,
        String location,
        Instant startsAt,
        @Schema(example = "350000") String ticketPriceVnd,
        int totalCapacity,
        long soldQuantity,
        long heldQuantity,
        long remainingQuantity
) {
}
