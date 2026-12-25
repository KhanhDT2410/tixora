package com.tixora.backend.exception;

import java.util.List;

public class ApiException extends RuntimeException {
    private final ApiErrorCode code;
    private final List<ApiError.FieldError> fieldErrors;

    public ApiException(ApiErrorCode code) {
        this(code, List.of());
    }

    private ApiException(ApiErrorCode code, List<ApiError.FieldError> fieldErrors) {
        super(code.name());
        this.code = code;
        this.fieldErrors = fieldErrors;
    }

    public static ApiException invalidField(String field, String message) {
        return new ApiException(ApiErrorCode.VALIDATION_FAILED, List.of(new ApiError.FieldError(field, message)));
    }

    public ApiErrorCode code() {
        return code;
    }

    public ApiError body() {
        return code.body(fieldErrors);
    }
}
