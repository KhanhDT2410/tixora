package com.tixora.backend.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record ReservationCreateRequest(
        @NotBlank @Pattern(regexp = "[1-9][0-9]*") String eventId,
        @NotNull @Min(1) @Max(4) Integer quantity
) {}
