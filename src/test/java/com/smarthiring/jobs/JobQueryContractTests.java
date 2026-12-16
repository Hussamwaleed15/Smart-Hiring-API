package com.smarthiring.jobs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.smarthiring.redis.RedisKeySchema;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JobQueryContractTests {
    private JobQueryRepository repository;
    private MockMvc mvc;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        repository = mock(JobQueryRepository.class);
        ObjectProvider<StringRedisTemplate> redisProvider = mock(ObjectProvider.class);
        ObjectProvider<RedisKeySchema> schemaProvider = mock(ObjectProvider.class);
        when(redisProvider.getIfAvailable()).thenReturn(null);
        when(schemaProvider.getIfAvailable()).thenReturn(null);

        var service = new JobQueryService(repository, redisProvider, schemaProvider);
        mvc = MockMvcBuilders.standaloneSetup(new JobQueryController(service)).build();
    }

    private static JobViewResponse sampleJob(long id, String status) {
        return new JobViewResponse(
                id,
                "Senior Backend Engineer",
                "Build distributed hiring APIs",
                "Cairo",
                true,
                List.of(new CreateJobRequest.Skill("java", 5, true)),
                List.of("docker"),
                new BigDecimal("3"),
                "BACHELOR",
                new CreateJobRequest.Weights(
                        new BigDecimal("0.50"),
                        new BigDecimal("0.20"),
                        new BigDecimal("0.10"),
                        new BigDecimal("0.20")
                ),
                10,
                false,
                null,
                status,
                1,
                new JobViewResponse.Counters(100, 95, 4, 2),
                42,
                "2026-12-16T00:00:00Z",
                "2026-12-16T01:00:00Z"
        );
    }

    @Test
    void listsJobsWithDefaultPaginationAndExactContractShape() throws Exception {
        when(repository.countByStatus("ALL")).thenReturn(2L);
        when(repository.listByStatus("ALL", 50, 0))
                .thenReturn(List.of(sampleJob(2001, "OPEN"), sampleJob(2002, "CLOSED")));

        mvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.limit").value(50))
                .andExpect(jsonPath("$.offset").value(0))
                .andExpect(jsonPath("$.jobs.length()").value(2))
                .andExpect(jsonPath("$.jobs[0].job_id").value(2001))
                .andExpect(jsonPath("$.jobs[0].counters.received").value(100))
                .andExpect(jsonPath("$.jobs[0].counters.shortlisted").value(2));
    }

    @Test
    void rejectsInvalidStatusAndPaginationParameters() throws Exception {
        mvc.perform(get("/api/v1/jobs?status=archived"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(get("/api/v1/jobs?limit=501"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(get("/api/v1/jobs?offset=-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void returnsJobByIdOrNotFound() throws Exception {
        when(repository.findById(2001L)).thenReturn(Optional.of(sampleJob(2001, "OPEN")));
        when(repository.findById(9999L)).thenReturn(Optional.empty());

        mvc.perform(get("/api/v1/jobs/2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job_id").value(2001))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.change_seq").value(42));

        mvc.perform(get("/api/v1/jobs/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("error"))
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
    }
}
