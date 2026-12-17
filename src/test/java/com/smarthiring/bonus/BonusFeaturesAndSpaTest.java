package com.smarthiring.bonus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.web.SpaForwardController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BonusFeaturesAndSpaTest {

    private ObjectMapper objectMapper;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        BonusFeaturesService service = new BonusFeaturesService();
        mockMvc = MockMvcBuilders.standaloneSetup(
                new BonusFeaturesController(service, null),
                new SpaForwardController()
        ).build();
    }

    @Test
    void registersListsAndDeletesWebhooks() throws Exception {
        MvcResult createRes = mockMvc.perform(post("/api/v1/bonus/jobs/2001/webhooks")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://hooks.example.com/top\",\"events\":[\"TOP_CHANGED\",\"DECISION_CHANGED\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.job_id").value(2001))
                .andExpect(jsonPath("$.events", hasSize(2)))
                .andReturn();

        JsonNode created = objectMapper.readTree(createRes.getResponse().getContentAsString());
        String webhookId = created.get("webhook_id").asText();

        mockMvc.perform(get("/api/v1/bonus/jobs/2001/webhooks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.webhooks", hasSize(1)));

        mockMvc.perform(delete("/api/v1/bonus/jobs/2001/webhooks/" + webhookId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("deleted"));
    }

    @Test
    void schedulesAndUpdatesInterviewStatus() throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/bonus/applications/app-42/interviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"interviewer\":\"Dr. Ahmed\",\"scheduled_at\":\"2026-12-20T10:00:00Z\",\"meeting_link\":\"https://meet.example.com/42\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andReturn();

        String interviewId = objectMapper.readTree(res.getResponse().getContentAsString()).get("interview_id").asText();

        mockMvc.perform(patch("/api/v1/bonus/interviews/" + interviewId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void issuesAndResolvesCandidateSelfServiceStatusToken() throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/bonus/applications/app-99/status-token"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.application_id").value("app-99"))
                .andReturn();

        String token = objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();

        mockMvc.perform(get("/api/v1/bonus/candidate-status/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application_id").value("app-99"))
                .andExpect(jsonPath("$.decision").value("NEW"));

        mockMvc.perform(get("/api/v1/bonus/candidate-status/invalid-token"))
                .andExpect(status().isNotFound());
    }

    @Test
    void forwardsSpaDashboardAndApplyRoutesToIndexHtml() throws Exception {
        mockMvc.perform(get("/dashboard/2001"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));

        mockMvc.perform(get("/apply/2001"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));

        assertEquals(200, mockMvc.perform(get("/apply")).andReturn().getResponse().getStatus());

        // Bonus pages must also survive a reload / a link opened directly (candidate tracking links especially).
        for (String route : new String[] {"/compare/2001", "/report/2001", "/monitoring", "/track/AbCdEf0123456789xyz"}) {
            mockMvc.perform(get(route))
                    .andExpect(status().isOk())
                    .andExpect(forwardedUrl("/index.html"));
        }
    }
}
