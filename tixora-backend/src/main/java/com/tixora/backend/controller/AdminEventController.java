package com.tixora.backend.controller;

import java.net.URI;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tixora.backend.dto.request.EventWriteRequest;
import com.tixora.backend.dto.response.AdminEventResponse;
import com.tixora.backend.dto.response.InventoryResponse;
import com.tixora.backend.service.EventService;

@RestController
@RequestMapping("/api/v1/admin/events")
@SecurityRequirement(name = "bearerAuth")
public class AdminEventController {
    private final EventService events;

    public AdminEventController(EventService events) {
        this.events = events;
    }

    @PostMapping
    @Operation(summary = "Create an event", description = "Requires ADMIN. The start time must be in the future.")
    @ApiResponse(responseCode = "201", description = "Event created", useReturnTypeSchema = true)
    public ResponseEntity<AdminEventResponse> create(@Valid @RequestBody EventWriteRequest request) {
        AdminEventResponse event = events.create(request);
        return ResponseEntity.created(URI.create("/api/v1/admin/events/" + event.id())).body(event);
    }

    @PutMapping("/{eventId}")
    @Operation(summary = "Replace editable event fields",
            description = "Requires ADMIN. Capacity must cover sold and actively held tickets.")
    public AdminEventResponse update(@Parameter(example = "42") @PathVariable String eventId,
            @Valid @RequestBody EventWriteRequest request) {
        return events.update(EventController.parseEventId(eventId), request);
    }

    @GetMapping("/{eventId}")
    @Operation(summary = "Read an event for editing", description = "Requires ADMIN. Returns authoritative inventory.")
    public ResponseEntity<AdminEventResponse> detail(@Parameter(example = "42") @PathVariable String eventId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(events.adminDetail(EventController.parseEventId(eventId)));
    }

    @GetMapping("/{eventId}/inventory")
    @Operation(summary = "Read current inventory", description = "Requires ADMIN. Counts exclude expired holds.")
    public ResponseEntity<InventoryResponse> inventory(@Parameter(example = "42") @PathVariable String eventId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(events.inventory(EventController.parseEventId(eventId)));
    }
}
