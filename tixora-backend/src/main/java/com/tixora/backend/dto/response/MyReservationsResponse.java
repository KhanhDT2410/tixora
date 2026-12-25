package com.tixora.backend.dto.response;

import java.util.List;

public record MyReservationsResponse(List<MyReservationResponse> items, int page, int size, boolean hasNext) {
}
