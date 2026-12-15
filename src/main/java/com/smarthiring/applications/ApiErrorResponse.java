package com.smarthiring.applications;

import java.util.Objects;

/**
 * Standard non-2xx contract error body: {"status":"error","code":"...","message":"..."}.
 */
public record ApiErrorResponse(
        String status,
        String code,
        String message
) {
    public static final String ERROR_STATUS = "error";

    public static ApiErrorResponse of(ApplicationErrorCode errorCode, String message) {
        Objects.requireNonNull(errorCode, "errorCode must not be null");
        String resolvedMessage = (message == null || message.isBlank())
                ? errorCode.code().toLowerCase().replace('_', ' ')
                : message;
        return new ApiErrorResponse(ERROR_STATUS, errorCode.code(), resolvedMessage);
    }
}
