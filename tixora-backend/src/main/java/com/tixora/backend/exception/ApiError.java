package com.tixora.backend.exception;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

public record ApiError(
        @Schema(example = "VALIDATION_FAILED") String code,
        @Schema(example = "The request is invalid.") String message,
        boolean retryable,
        List<FieldError> fieldErrors
) {
    public record FieldError(String field, String message) {
    }
}
