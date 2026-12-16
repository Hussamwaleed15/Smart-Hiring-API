package com.smarthiring.applications;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ApplicationDecisionController {

    private final ApplicationDecisionService service;
    private final ObjectMapper objectMapper;

    public ApplicationDecisionController(ApplicationDecisionService service, ObjectMapper objectMapper) {
        this.service = Objects.requireNonNull(service, "service must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    }

    @PatchMapping(path = "/api/v1/applications/{application_id}/decision", produces = "application/json")
    public ResponseEntity<UpdateDecisionResponse> updateDecision(
            @PathVariable("application_id") String applicationId,
            @RequestBody(required = false) byte[] body
    ) {
        if (body == null || body.length == 0) {
            throw new DecisionContractException(422, "INVALID_DECISION", "request body must not be empty");
        }
        UpdateDecisionRequest request;
        try {
            request = objectMapper.readValue(new String(body, StandardCharsets.UTF_8), UpdateDecisionRequest.class);
        } catch (IOException e) {
            throw new DecisionContractException(400, "INVALID_JSON", "request body must be valid JSON");
        }
        return ResponseEntity.ok(service.updateDecision(applicationId, request));
    }

    @ExceptionHandler(DecisionContractException.class)
    public ResponseEntity<ApiErrorResponse> handleDecisionException(DecisionContractException exception) {
        return ResponseEntity.status(HttpStatus.valueOf(exception.httpStatus())).body(exception.toErrorResponse());
    }
}
