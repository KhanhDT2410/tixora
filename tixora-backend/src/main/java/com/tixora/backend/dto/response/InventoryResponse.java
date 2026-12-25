package com.tixora.backend.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

public record InventoryResponse(
        @Schema(example = "42") String eventId,
        int totalCapacity,
        long soldQuantity,
        long heldQuantity,
        long remainingQuantity
) {
}
