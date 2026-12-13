package com.smarthiring.jobs;

import org.springframework.http.HttpStatus;

final class JobRequestException extends RuntimeException {
    final HttpStatus status;
    final String code;

    JobRequestException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    static JobRequestException validation(String field) {
        return new JobRequestException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "invalid or missing " + field);
    }

    static JobRequestException invalidJob(String message) {
        return new JobRequestException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_JOB", message);
    }

    static JobRequestException invalidWeights() {
        return new JobRequestException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_WEIGHTS", "invalid scoring weights");
    }
}
