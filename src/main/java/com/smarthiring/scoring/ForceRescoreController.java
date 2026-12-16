package com.smarthiring.scoring;

import com.smarthiring.applications.ApiErrorResponse;
import com.smarthiring.applications.ApplicationContractException;
import com.smarthiring.applications.ApplicationErrorCode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ForceRescoreController {
    private final RescoreCoordinatorService coordinatorService;

    public ForceRescoreController(RescoreCoordinatorService coordinatorService) {
        this.coordinatorService = coordinatorService;
    }

    @PostMapping(path = "/api/v1/jobs/{job_id}/rescore", produces = "application/json")
    public ResponseEntity<ForceRescoreResponse> forceRescore(@PathVariable("job_id") long jobId) {
        ForceRescoreResponse response = coordinatorService.triggerForceRescore(jobId);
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
