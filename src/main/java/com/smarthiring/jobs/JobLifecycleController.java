package com.smarthiring.jobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/v1/jobs")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class JobLifecycleController {
    private final JobLifecycleService service;

    JobLifecycleController(JobLifecycleService service) {
        this.service = service;
    }

    @PostMapping(path = "/{jobId}/close", produces = "application/json")
    ResponseEntity<CloseJobResponse> closeJob(@PathVariable("jobId") long jobId) {
        return ResponseEntity.ok(service.close(jobId));
    }

    @DeleteMapping(path = "/{jobId}", produces = "application/json")
    ResponseEntity<DeleteJobResponse> deleteJob(@PathVariable("jobId") long jobId) {
        return ResponseEntity.ok(service.delete(jobId));
    }

    @ExceptionHandler(JobRequestException.class)
    ResponseEntity<ErrorBody> handleJobError(JobRequestException error) {
        return ResponseEntity.status(error.status)
                .body(new ErrorBody("error", error.code, error.getMessage()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorBody> handleTypeMismatch(MethodArgumentTypeMismatchException error) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ErrorBody("error", "VALIDATION_ERROR", "invalid parameter: " + error.getName()));
    }

    record ErrorBody(String status, String code, String message) {
    }
}
