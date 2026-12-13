package com.smarthiring.jobs;

import java.io.IOException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class CreateJobController {
    private final CreateJobService service;
    private final ObjectReader reader;

    CreateJobController(CreateJobService service, ObjectMapper mapper) {
        this.service = service;
        reader = mapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    @PostMapping(path = "/api/v1/jobs", produces = "application/json")
    ResponseEntity<Created> create(@RequestBody(required = false) byte[] body) {
        if (body == null || body.length == 0) throw invalidBody();
        JsonNode json;
        try {
            json = reader.readTree(body);
        } catch (IOException exception) {
            throw new JobRequestException(HttpStatus.BAD_REQUEST, "INVALID_JSON", "malformed JSON");
        }
        if (!json.isObject()) throw invalidBody();
        CreateJobRequest request = CreateJobRequest.read(json);
        service.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created("created", request.jobId(), 1));
    }

    @ExceptionHandler(JobRequestException.class)
    ResponseEntity<ErrorBody> handle(JobRequestException error) {
        return ResponseEntity.status(error.status).body(new ErrorBody("error", error.code, error.getMessage()));
    }

    private static JobRequestException invalidBody() {
        return new JobRequestException(HttpStatus.BAD_REQUEST, "INVALID_BODY", "expected a JSON object");
    }

    record Created(String status, @JsonProperty("job_id") long jobId, int version) {}
    record ErrorBody(String status, String code, String message) {}
}
