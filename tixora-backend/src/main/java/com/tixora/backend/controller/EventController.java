package com.tixora.backend.controller;

import java.time.Clock;

import jakarta.servlet.http.HttpServletResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tixora.backend.dto.response.EventDetailResponse;
import com.tixora.backend.dto.response.EventPageResponse;
import com.tixora.backend.exception.ApiException;
import com.tixora.backend.service.PublicEventCache;

@RestController
@RequestMapping("/api/v1/events")
public class EventController {
    private final PublicEventCache events;

    private final Clock clock;

    public EventController(PublicEventCache events, Clock clock) {
        this.clock = clock;
        this.events = events;
    }

    @GetMapping
    @Operation(summary = "Browse public events", description = "Sorted by start time, then numeric event ID.")
    public EventPageResponse list(
            HttpServletResponse response,
            @Parameter(description = "Literal case-insensitive name substring, up to 200 characters after trimming.")
            @RequestParam(required = false) String q,
            @Parameter(description = "Zero-based page number.", example = "0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "Page size from 1 to 100.", example = "10")
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size
    ) {
        var pageData = events.list(q, page, size);
        response.setHeader("X-Server-Time", clock.instant().toString());
        return pageData;
    }

    @GetMapping("/{eventId}")
    @Operation(summary = "Read a public event")
    public EventDetailResponse detail(@Parameter(example = "42") @PathVariable String eventId,
            HttpServletResponse response) {
        var event = events.detail(parseEventId(eventId));
        response.setHeader("X-Server-Time", clock.instant().toString());
        return event;
    }

    static long parseEventId(String value) {
        if (value.matches("[0-9]{1,19}")) {
            try {
                long eventId = Long.parseLong(value);
                if (eventId > 0) {
                    return eventId;
                }
            } catch (NumberFormatException exception) {
                throw ApiException.invalidField("eventId", "Event ID exceeds the supported range.");
            }
        }
        throw ApiException.invalidField("eventId", "Event ID must be a positive decimal string.");
    }
}
