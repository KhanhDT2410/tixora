package com.tixora.backend.dto.response;

import java.util.List;

public record AdminEventPageResponse(List<AdminEventResponse> items, int page, int size, boolean hasNext) {
}
