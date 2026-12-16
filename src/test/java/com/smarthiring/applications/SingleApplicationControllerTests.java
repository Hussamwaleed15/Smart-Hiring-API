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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SingleApplicationControllerTests {

    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");

    private ApplicationJobGuard jobGuard;
    private ApplicationDeduplicationStore dedupStore;
    private ApplicationEventPublisher publisher;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        jobGuard = mock(ApplicationJobGuard.class);
        dedupStore = mock(ApplicationDeduplicationStore.class);
        publisher = mock(ApplicationEventPublisher.class);
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        SingleApplicationService service = new SingleApplicationService(
                new ApplicationJsonCodec(),
                jobGuard,
                dedupStore,
                publisher,
                new SystemMetricsRegistry(fixedClock),
                fixedClock
        );
        mockMvc = MockMvcBuilders.standaloneSetup(new SingleApplicationController(service)).build();
    }

    @Test
    void postValidApplicationReturns202Accepted() throws Exception {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "sara.ali@example.com", "run1-2001-0001"))
                .thenReturn(EmailReservationStatus.RESERVED);

        String body = """
                {
                  "application_id": "run1-2001-0001",
                  "candidate": { "name": "Sara Ali", "email": "sara.ali@example.com", "location": "Cairo" },
                  "cv_text": "Backend engineer with Python and Kafka",
                  "skills": ["python", "kafka"],
                  "years_experience": 5,
                  "education": "MASTER"
                }
                """;

        mockMvc.perform(post("/api/v1/jobs/2001/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"))
                .andExpect(jsonPath("$.application_id").value("run1-2001-0001"))
                .andExpect(jsonPath("$.duplicate").doesNotExist());
    }

    @Test
    void postReplayReturns202WithDuplicateTrue() throws Exception {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "sara.ali@example.com", "run1-2001-0001"))
                .thenReturn(EmailReservationStatus.IDEMPOTENT_REPLAY);

        String body = """
                {
                  "application_id": "run1-2001-0001",
                  "candidate": { "name": "Sara Ali", "email": "sara.ali@example.com" },
                  "cv_text": "Backend engineer"
                }
                """;

        mockMvc.perform(post("/api/v1/jobs/2001/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"))
                .andExpect(jsonPath("$.application_id").value("run1-2001-0001"))
                .andExpect(jsonPath("$.duplicate").value(true));
    }

    @Test
    void postInvalidJsonAndEmptyBodyReturn400() throws Exception {
        mockMvc.perform(post("/api/v1/jobs/2001/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{broken"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value("error"))
                .andExpect(jsonPath("$.code").value("INVALID_JSON"));

        mockMvc.perform(post("/api/v1/jobs/2001/applications")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_BODY"));
    }

    @Test
    void postUnknownOrClosedJobReturns404And409() throws Exception {
        String body = """
                {
                  "candidate": { "name": "Omar", "email": "omar@example.com" },
                  "cv_text": "Java developer"
                }
                """;

        when(jobGuard.requireOpenJob(9999L))
                .thenThrow(new ApplicationContractException(ApplicationErrorCode.JOB_NOT_FOUND, "job not found"));
        mockMvc.perform(post("/api/v1/jobs/9999/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));

        when(jobGuard.requireOpenJob(2002L))
                .thenThrow(new ApplicationContractException(ApplicationErrorCode.JOB_CLOSED, "job is closed"));
        mockMvc.perform(post("/api/v1/jobs/2002/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("JOB_CLOSED"));
    }

    @Test
    void postDuplicateEmailAndValidationErrorsReturnContractCodes() throws Exception {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "dup@example.com", "app-2"))
                .thenReturn(EmailReservationStatus.DUPLICATE_EMAIL);

        String dupBody = """
                {
                  "application_id": "app-2",
                  "candidate": { "name": "Omar", "email": "dup@example.com" },
                  "cv_text": "Java developer"
                }
                """;
        mockMvc.perform(post("/api/v1/jobs/2001/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(dupBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_APPLICATION"));

        String badEmail = """
                {
                  "candidate": { "name": "Omar", "email": "not-an-email" },
                  "cv_text": "Java developer"
                }
                """;
        mockMvc.perform(post("/api/v1/jobs/2001/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badEmail))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_EMAIL"));

        String badEducation = """
                {
                  "candidate": { "name": "Omar", "email": "omar@example.com" },
                  "cv_text": "Java developer",
                  "education": "POSTDOC"
                }
                """;
        mockMvc.perform(post("/api/v1/jobs/2001/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badEducation))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_EDUCATION"));
    }

    @Test
    void postKafkaFailureReturns503Unavailable() throws Exception {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "sara@example.com", "app-503"))
                .thenReturn(EmailReservationStatus.RESERVED);
        doThrow(new ApplicationContractException(ApplicationErrorCode.UNAVAILABLE, "kafka unavailable"))
                .when(publisher).publish(any());

        String body = """
                {
                  "application_id": "app-503",
                  "candidate": { "name": "Sara", "email": "sara@example.com" },
                  "cv_text": "Python engineer"
                }
                """;
        mockMvc.perform(post("/api/v1/jobs/2001/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("UNAVAILABLE"));
    }
}
