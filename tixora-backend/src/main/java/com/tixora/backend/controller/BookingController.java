package com.tixora.backend.controller;

import java.net.URI;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import com.tixora.backend.dto.request.ReservationCreateRequest;
import com.tixora.backend.dto.response.CancellationResponse;
import com.tixora.backend.dto.response.MyReservationsResponse;
import com.tixora.backend.dto.response.MyTicketsResponse;
import com.tixora.backend.dto.response.PaymentConfirmationResponse;
import com.tixora.backend.dto.response.ReservationResponse;
import com.tixora.backend.exception.ApiException;
import com.tixora.backend.service.BookingService;

@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name = "bearerAuth")
public class BookingController {
    private final BookingService booking;
    public BookingController(BookingService booking) { this.booking = booking; }

    @PostMapping("/reservations")
    @Operation(summary = "Hold tickets for five minutes", description = "Requires USER. Quantity 1-4. Each successful call creates a new reservation; do not automatically retry an ambiguous response.")
    public ResponseEntity<ReservationResponse> create(@Valid @RequestBody ReservationCreateRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        var result = booking.create(request, jwt.getSubject());
        return ResponseEntity.created(URI.create("/api/v1/reservations/" + result.id()))
                .cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping("/reservations/{reservationId}")
    @Operation(summary = "Read owned reservation and server countdown time", description = "Requires USER. Overdue pending holds are reported as expired without mutation.")
    public ResponseEntity<ReservationResponse> detail(@PathVariable String reservationId, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(booking.detail(id(reservationId), jwt.getSubject()));
    }

    @PostMapping("/reservations/{reservationId}/cancel")
    @Operation(summary = "Cancel active reservation", description = "Requires USER. Repeated cancellation returns the original cancellation timestamp.")
    public ResponseEntity<CancellationResponse> cancel(@PathVariable String reservationId, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(booking.cancel(id(reservationId), jwt.getSubject()));
    }

    @PostMapping("/reservations/{reservationId}/confirm-payment")
    @Operation(summary = "Simulate payment and issue tickets", description = "Requires USER. Atomic and idempotent; a repeated confirmation returns the same ticket IDs.")
    public ResponseEntity<PaymentConfirmationResponse> confirm(@PathVariable String reservationId, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(booking.confirm(id(reservationId), jwt.getSubject()));
    }

    @GetMapping("/me/tickets")
    @Operation(summary = "List my purchased tickets", description = "Requires USER. Ordered by confirmation descending, then ticket ID ascending.")
    public ResponseEntity<MyTicketsResponse> myTickets(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(booking.myTickets(jwt.getSubject(), page, size));
    }

    @GetMapping("/me/reservations")
    @Operation(summary = "List my reservations", description = "Requires USER. Only reservations owned by the authenticated subject are returned.")
    public ResponseEntity<MyReservationsResponse> myReservations(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(booking.myReservations(jwt.getSubject(), page, size));
    }

    private static UUID id(String value) {
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException invalid) { throw ApiException.invalidField("reservationId", "Reservation ID must be a UUID."); }
    }
}
