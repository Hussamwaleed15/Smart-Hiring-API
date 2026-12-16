package com.smarthiring.ranking;

import com.smarthiring.applications.ApiErrorResponse;
import com.smarthiring.applications.ApplicationErrorCode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Objects;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class JobStatsController {

    private final JobAnalyticsRepository analyticsRepository;

    public JobStatsController(JobAnalyticsRepository analyticsRepository) {
        this.analyticsRepository = Objects.requireNonNull(analyticsRepository, "analyticsRepository must not be null");
    }

    @GetMapping(path = "/api/v1/jobs/{job_id}/stats", produces = "application/json")
    public ResponseEntity<JobStatsResponse> getJobStats(@PathVariable("job_id") long jobId) {
        JobStatsResponse stats = analyticsRepository.loadJobStats(jobId)
                .orElseThrow(() -> new JobNotFoundException(jobId));
        return ResponseEntity.ok(stats);
    }

    @ExceptionHandler(JobNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleJobNotFound(JobNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiErrorResponse.of(ApplicationErrorCode.JOB_NOT_FOUND, exception.getMessage()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiErrorResponse.of(ApplicationErrorCode.VALIDATION_ERROR, "job_id must be a valid integer"));
    }
}
