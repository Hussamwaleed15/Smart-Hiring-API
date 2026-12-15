package com.smarthiring.applications;

import java.util.Objects;

/**
 * Exception carrying an exact contract error code, HTTP status, and error payload.
 */
public class ApplicationContractException extends RuntimeException {
    private final ApplicationErrorCode errorCode;
    private final ApiErrorResponse response;

    public ApplicationContractException(ApplicationErrorCode errorCode, String message) {
        super(message);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
        this.response = ApiErrorResponse.of(errorCode, message);
    }

    public ApplicationContractException(ApplicationErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
        this.response = ApiErrorResponse.of(errorCode, message);
    }

    public ApplicationErrorCode errorCode() {
        return errorCode;
    }

    public int httpStatus() {
        return errorCode.httpStatus();
    }

    public ApiErrorResponse response() {
        return response;
    }
}
