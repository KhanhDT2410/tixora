package com.tixora.backend.dto.response;
import java.time.Instant;
import java.util.UUID;
import com.tixora.backend.enums.ReservationStatus;
public record CancellationResponse(UUID reservationId, ReservationStatus status, Instant cancelledAt) {}
