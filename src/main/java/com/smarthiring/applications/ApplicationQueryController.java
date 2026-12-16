package com.smarthiring.applications;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.math.BigDecimal;
import java.util.List;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ApplicationQueryController {

    private final ApplicationQueryService service;

    public ApplicationQueryController(ApplicationQueryService service) {
        this.service = service;
    }

    @GetMapping(path = "/api/v1/applications/{application_id}", produces = "application/json")
    public ResponseEntity<ApplicationViewResponse> getApplication(
            @PathVariable("application_id") String applicationId
    ) {
        return ResponseEntity.ok(service.getApplication(applicationId));
    }

    @GetMapping(path = "/api/v1/jobs/{job_id}/applications", produces = "application/json")
    public ResponseEntity<ApplicationSearchResponse> searchApplications(
            @PathVariable("job_id") long jobId,
            @RequestParam(name = "decision", required = false, defaultValue = "all") String decision,
            @RequestParam(name = "processing_status", required = false, defaultValue = "all") String processingStatus,
            @RequestParam(name = "min_score", required = false, defaultValue = "0") BigDecimal minScore,
            @RequestParam(name = "skill", required = false) List<String> skills,
            @RequestParam(name = "knocked_out", required = false, defaultValue = "all") String knockedOut,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "sort", required = false, defaultValue = "score") String sort,
            @RequestParam(name = "limit", required = false, defaultValue = "50") Integer limit,
            @RequestParam(name = "offset", required = false, defaultValue = "0") Integer offset
    ) {
        ApplicationSearchCriteria criteria = ApplicationSearchCriteria.parse(
                jobId,
                decision,
                processingStatus,
                minScore,
                skills,
                knockedOut,
                q,
                sort,
                limit,
                offset
        );
        return ResponseEntity.ok(service.searchApplications(criteria));
    }

    @ExceptionHandler(ApplicationContractException.class)
    public ResponseEntity<ApiErrorResponse> handleContractException(ApplicationContractException exception) {
        return ResponseEntity.status(exception.httpStatus()).body(exception.response());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiErrorResponse.of(ApplicationErrorCode.VALIDATION_ERROR, "invalid query or path parameter"));
    }
}
