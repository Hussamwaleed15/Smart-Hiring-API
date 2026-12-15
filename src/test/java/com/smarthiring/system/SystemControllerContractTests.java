package com.smarthiring.system;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SystemControllerContractTests {
    private static final Instant FIXED_TIME = Instant.parse("2026-12-16T01:00:00Z");

    private static DependencyHealthCheck check(String name, boolean healthy) {
        return new DependencyHealthCheck() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public boolean isHealthy() {
                return healthy;
            }
        };
    }

    @Test
    void healthReturnsOkWithIsoTimestampWhenAllDependenciesAreUp() throws Exception {
        Clock clock = Clock.fixed(FIXED_TIME, ZoneOffset.UTC);
        var healthService = new SystemHealthService(
                List.of(check("postgres", true), check("redis", true), check("kafka", true)),
                clock
        );
        var statsService = new SystemStatsService(new SystemMetricsRegistry(clock), null, null);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SystemController(healthService, statsService)).build();

        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.time").value("2026-12-16T01:00:00Z"));
    }

    @Test
    void healthReturnsServiceUnavailableWhenAnyDependencyIsDown() throws Exception {
        Clock clock = Clock.fixed(FIXED_TIME, ZoneOffset.UTC);
        var healthService = new SystemHealthService(
                List.of(check("postgres", true), check("redis", false), check("kafka", true)),
                clock
        );
        var statsService = new SystemStatsService(new SystemMetricsRegistry(clock), null, null);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SystemController(healthService, statsService)).build();

        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("error"))
                .andExpect(jsonPath("$.code").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("unreachable dependencies: redis"));
    }

    @Test
    void statsReturnsAllRequiredContractFields() throws Exception {
        Clock clock = Clock.fixed(FIXED_TIME, ZoneOffset.UTC);
        var registry = new SystemMetricsRegistry(clock);
        registry.recordApplicationReceived(100);
        registry.recordApplicationScored(85);
        registry.recordApplicationDuplicate();
        registry.recordApplicationRejected();
        registry.recordApplicationFailed();
        registry.recordRequest();
        registry.setJobsCount(3);
        registry.incrementSseClients();
        registry.incrementSseClients();

        var healthService = new SystemHealthService(List.of(), clock);
        var statsService = new SystemStatsService(registry, null, null);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SystemController(healthService, statsService)).build();

        mvc.perform(get("/api/v1/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applications_received").value(100))
                .andExpect(jsonPath("$.applications_scored").value(85))
                .andExpect(jsonPath("$.applications_duplicate").value(1))
                .andExpect(jsonPath("$.applications_rejected").value(1))
                .andExpect(jsonPath("$.applications_failed").value(1))
                .andExpect(jsonPath("$.queue_lag").value(15))
                .andExpect(jsonPath("$.applications_per_sec").isNumber())
                .andExpect(jsonPath("$.scored_per_sec").isNumber())
                .andExpect(jsonPath("$.requests").value(1))
                .andExpect(jsonPath("$.jobs").value(3))
                .andExpect(jsonPath("$.sse_clients").value(2))
                .andExpect(jsonPath("$.uptime_sec").value(0.0));
    }
}
