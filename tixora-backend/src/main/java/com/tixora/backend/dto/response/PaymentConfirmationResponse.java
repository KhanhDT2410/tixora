package com.tixora.backend.dto.response;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import com.tixora.backend.enums.ReservationStatus;
public record PaymentConfirmationResponse(UUID reservationId, String eventId, ReservationStatus status,
 int quantity, String unitPriceVnd, String totalPriceVnd, Instant confirmedAt, List<UUID> ticketIds) {}
