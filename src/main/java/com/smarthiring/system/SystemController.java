package com.smarthiring.system;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SystemController {
    private final SystemHealthService healthService;
    private final SystemStatsService statsService;

    public SystemController(SystemHealthService healthService, SystemStatsService statsService) {
        this.healthService = healthService;
        this.statsService = statsService;
    }

    @GetMapping(path = "/health", produces = "application/json")
    public ResponseEntity<?> health() {
        HealthReport report = healthService.check();
        if (report.healthy()) {
            return ResponseEntity.ok(new HealthResponse("ok", report.timestamp().toString()));
        }
        String message = "unreachable dependencies: " + String.join(", ", report.unavailableDependencies());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(SystemErrorResponse.unavailable(message));
    }

    @GetMapping(path = "/stats", produces = "application/json")
    public ResponseEntity<SystemStatsResponse> stats() {
        return ResponseEntity.ok(statsService.getStats());
    }
}
