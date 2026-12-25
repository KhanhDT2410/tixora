package com.tixora.backend.dto.response;

import java.util.List;

public record EventPageResponse(List<EventSummaryResponse> items, int page, int size, boolean hasNext) {
}
