package com.smarthiring.applications;

import com.smarthiring.system.SystemMetricsRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BatchApplicationControllerTests {

    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");

    private ApplicationJobGuard jobGuard;
    private ApplicationDeduplicationStore dedupStore;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        jobGuard = mock(ApplicationJobGuard.class);
        dedupStore = mock(ApplicationDeduplicationStore.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        BatchApplicationService service = new BatchApplicationService(
                new ApplicationJsonCodec(),
                jobGuard,
                dedupStore,
                publisher,
                new SystemMetricsRegistry(fixedClock),
                fixedClock
        );
        mockMvc = MockMvcBuilders.standaloneSetup(new BatchApplicationController(service)).build();
    }

    @Test
    void postBatchReturns202WithMixedCounts() throws Exception {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "sara@example.com", "b-1")).thenReturn(EmailReservationStatus.RESERVED);
        when(dedupStore.reserve(2001L, "omar@example.com", "b-2")).thenReturn(EmailReservationStatus.IDEMPOTENT_REPLAY);

        String body = """
                {
                  "applications": [
                    {
                      "application_id": "b-1",
                      "candidate": { "name": "Sara Ali", "email": "sara@example.com" },
                      "cv_text": "Python engineer"
                    },
                    {
                      "application_id": "b-2",
                      "candidate": { "name": "Omar Hassan", "email": "omar@example.com" },
                      "cv_text": "Java engineer"
                    },
                    {
                      "application_id": "b-3",
                      "candidate": { "name": "Invalid", "email": "not-an-email" },
                      "cv_text": "CV"
                    }
                  ]
                }
                """;

        mockMvc.perform(post("/api/v1/jobs/2001/applications/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"))
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.duplicates").value(1))
                .andExpect(jsonPath("$.rejected").value(1))
                .andExpect(jsonPath("$.errors[0].index").value(2))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_EMAIL"));
    }

    @Test
    void postBatchReturns404ForUnknownJobAnd400ForBadJson() throws Exception {
        mockMvc.perform(post("/api/v1/jobs/2001/applications/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_JSON"));

        when(jobGuard.requireOpenJob(9999L))
                .thenThrow(new ApplicationContractException(ApplicationErrorCode.JOB_NOT_FOUND, "job not found"));
        String body = """
                {
                  "applications": [
                    {
                      "candidate": { "name": "Sara", "email": "sara@example.com" },
                      "cv_text": "Python"
                    }
                  ]
                }
                """;
        mockMvc.perform(post("/api/v1/jobs/9999/applications/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
    }
}
