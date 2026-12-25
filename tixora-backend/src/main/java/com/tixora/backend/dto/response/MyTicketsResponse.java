package com.tixora.backend.dto.response;
import java.util.List;
public record MyTicketsResponse(List<PurchasedTicketResponse> items, int page, int size, boolean hasNext) {}
