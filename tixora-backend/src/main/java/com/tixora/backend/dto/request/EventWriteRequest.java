package com.tixora.backend.dto.request;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record EventWriteRequest(
        @Pattern(regexp = "[^\\x00]*", message = "Text cannot contain NUL characters.")
        @NotBlank @Size(max = 200) @Schema(example = "Saigon Jazz Night") String name,
        @Pattern(regexp = "[^\\x00]*", message = "Text cannot contain NUL characters.")
        @NotBlank @Size(max = 2000) @Schema(example = "An evening of live jazz.") String description,
        @Pattern(regexp = "[^\\x00]*", message = "Text cannot contain NUL characters.")
        @NotBlank @Size(max = 255) @Schema(example = "Ho Chi Minh City") String location,
        @NotNull @Pattern(regexp = "^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]{1,6})?Z$")
        @Schema(format = "date-time", example = "2027-03-20T12:00:00Z") String startsAt,
        @NotNull @Pattern(regexp = "[1-9][0-9]{0,18}",
                message = "Ticket price must be a positive whole-VND decimal string with at most 19 digits.")
        @Schema(example = "350000") String ticketPriceVnd,
        @NotNull @Positive @Schema(example = "200") Integer totalCapacity
) {
    public EventWriteRequest {
        name = name == null ? null : name.strip();
        description = description == null ? null : description.strip();
        location = location == null ? null : location.strip();
    }

    public Instant startInstant() {
        return LocalDateTime.parse(startsAt.substring(0, startsAt.length() - 1)).toInstant(ZoneOffset.UTC);
    }
}
