package com.smarthiring.applications;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.nio.charset.StandardCharsets;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class BatchApplicationController {
    private final BatchApplicationService service;

    public BatchApplicationController(BatchApplicationService service) {
        this.service = service;
    }

    @PostMapping(path = "/api/v1/jobs/{job_id}/applications/batch", produces = "application/json")
    public ResponseEntity<BatchApplicationResponse> applyBatch(
            @PathVariable("job_id") long jobId,
            @RequestBody(required = false) byte[] body
    ) {
        if (body == null || body.length == 0) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_BODY,
                    "request body must not be empty"
            );
        }
        if (body.length > ApplicationLimits.BATCH_MAX_BODY_BYTES) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.BATCH_TOO_LARGE,
                    "batch request body exceeds 20 MB limit"
            );
        }
        String rawJson = new String(body, StandardCharsets.UTF_8);
        BatchApplicationResponse response = service.submitRawBatch(jobId, rawJson, body.length);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    @ExceptionHandler(ApplicationContractException.class)
    public ResponseEntity<ApiErrorResponse> handleContractException(ApplicationContractException exception) {
        return ResponseEntity.status(exception.httpStatus()).body(exception.response());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handlePathTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiErrorResponse.of(ApplicationErrorCode.INVALID_BODY, "job_id must be a valid integer"));
    }
}
