package com.smarthiring.applications;

/**
 * Contract error codes and HTTP status mappings applicable to application routes 6–9.
 */
public enum ApplicationErrorCode {
    VALIDATION_ERROR(400),
    INVALID_JSON(400),
    INVALID_BODY(400),
    UNAUTHORIZED(401),
    JOB_NOT_FOUND(404),
    APPLICATION_NOT_FOUND(404),
    DUPLICATE_APPLICATION(409),
    JOB_CLOSED(409),
    BATCH_TOO_LARGE(413),
    CV_TOO_LARGE(413),
    UNSUPPORTED_CV_TYPE(415),
    INVALID_APPLICATION(422),
    INVALID_EMAIL(422),
    INVALID_SKILLS(422),
    INVALID_EDUCATION(422),
    INVALID_EXPERIENCE(422),
    RATE_LIMITED(429),
    UNAVAILABLE(503);

    private final int httpStatus;

    ApplicationErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String code() {
        return name();
    }
}
