package com.tixora.backend.dto.response;
import java.time.Instant;
import java.util.UUID;
public record PurchasedTicketResponse(UUID ticketId, UUID reservationId, Instant confirmedAt,
 String unitPriceVnd, EventInfo event) {
 public record EventInfo(String id, String name, Instant startsAt, String location) {}
}
