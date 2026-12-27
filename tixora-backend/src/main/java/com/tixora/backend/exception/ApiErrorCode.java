package com.tixora.backend.exception;

import java.util.List;

import org.springframework.http.HttpStatus;

public enum ApiErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "The request is invalid."),
    AUTHENTICATION_REQUIRED(HttpStatus.UNAUTHORIZED, "Authentication is required."),
    INVALID_ACCESS_TOKEN(HttpStatus.UNAUTHORIZED, "The access token is invalid or expired."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "You do not have permission to perform this action."),
    EVENT_NOT_FOUND(HttpStatus.NOT_FOUND, "The event was not found."),
    RESERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, "The reservation was not found."),
    EVENT_VERSION_CONFLICT(HttpStatus.CONFLICT, "Another edit was saved. Reload the event and review the changes before saving."),
    EVENT_STARTED(HttpStatus.CONFLICT, "The event has started."),
    INSUFFICIENT_INVENTORY(HttpStatus.CONFLICT, "There are not enough tickets remaining for this request."),
    TICKET_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "The four-ticket limit would be exceeded."),
    RESERVATION_CONFIRMED(HttpStatus.CONFLICT, "A confirmed reservation cannot be cancelled."),
    RESERVATION_CANCELLED(HttpStatus.CONFLICT, "A cancelled reservation cannot be confirmed."),
    RESERVATION_EXPIRED(HttpStatus.CONFLICT, "The reservation has expired."),
    CAPACITY_BELOW_ALLOCATED(HttpStatus.CONFLICT, "Capacity cannot be less than sold and actively held tickets."),
    BOOKING_CONTENTION(HttpStatus.SERVICE_UNAVAILABLE, "The operation could not acquire a database lock. Try again.", true),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");

    private final HttpStatus status;
    private final String message;
    private final boolean retryable;

    ApiErrorCode(HttpStatus status, String message) {
        this(status, message, false);
    }

    ApiErrorCode(HttpStatus status, String message, boolean retryable) {
        this.status = status;
        this.message = message;
        this.retryable = retryable;
    }

    public HttpStatus status() {
        return status;
    }

    public ApiError body() {
        return body(List.of());
    }

    public ApiError body(List<ApiError.FieldError> fieldErrors) {
        return new ApiError(name(), message, retryable, fieldErrors);
    }
}
