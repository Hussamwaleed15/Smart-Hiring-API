package com.smarthiring.jobs;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/v1/jobs")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class JobQueryController {
    private final JobQueryService service;

    JobQueryController(JobQueryService service) {
        this.service = service;
    }

    @GetMapping(produces = "application/json")
    ResponseEntity<JobListResponse> listJobs(
            @RequestParam(name = "status", defaultValue = "all") String status,
            @RequestParam(name = "limit", defaultValue = "50") int limit,
            @RequestParam(name = "offset", defaultValue = "0") int offset
    ) {
        return ResponseEntity.ok(service.list(status, limit, offset));
    }

    @GetMapping(path = "/{jobId}", produces = "application/json")
    ResponseEntity<JobViewResponse> getJob(@PathVariable("jobId") long jobId) {
        return ResponseEntity.ok(service.getById(jobId));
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
