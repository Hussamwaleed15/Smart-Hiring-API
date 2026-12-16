package com.smarthiring.jobs;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.io.IOException;

@RestController
@RequestMapping("/api/v1/jobs")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class UpdateJobController {
    private final UpdateJobService service;
    private final ObjectReader reader;

    UpdateJobController(UpdateJobService service, ObjectMapper mapper) {
        this.service = service;
        this.reader = mapper.readerFor(JsonNode.class)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    @PatchMapping(path = "/{jobId}", produces = "application/json")
    ResponseEntity<UpdateJobResponse> updateJob(
            @PathVariable("jobId") long jobId,
            @RequestBody(required = false) byte[] body
    ) {
        if (body == null || body.length == 0) {
            throw new JobRequestException(HttpStatus.BAD_REQUEST, "INVALID_BODY", "expected a JSON object");
        }
        JsonNode json;
        try {
            json = reader.readTree(body);
        } catch (IOException ex) {
            throw new JobRequestException(HttpStatus.BAD_REQUEST, "INVALID_JSON", "malformed JSON");
        }
        UpdateJobRequest patch = UpdateJobRequest.read(json);
        return ResponseEntity.ok(service.update(jobId, patch));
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
