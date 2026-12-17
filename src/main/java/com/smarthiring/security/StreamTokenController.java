package com.smarthiring.security;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Optional, backward-compatible route: issues an SSE token (the caller must pass the API key when AUTH is on). */
@RestController
public class StreamTokenController {

    private final ObjectProvider<StreamTokenService> tokens;

    public StreamTokenController(ObjectProvider<StreamTokenService> tokens) {
        this.tokens = tokens;
    }

    @PostMapping(path = "/api/v1/jobs/{job_id}/stream-token", produces = "application/json")
    public ResponseEntity<Map<String, Object>> issue(@PathVariable("job_id") long jobId) {
        StreamTokenService service = tokens.getIfAvailable();
        if (service == null || jobId <= 0) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("status", "error", "code", "UNAVAILABLE", "message", "stream tokens unavailable"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("job_id", jobId);
        body.put("stream_token", service.issue(jobId));
        body.put("expires_in", StreamTokenService.TTL_SECONDS);
        return ResponseEntity.ok(body);
    }
}
