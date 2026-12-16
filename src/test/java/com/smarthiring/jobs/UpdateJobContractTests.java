package com.smarthiring.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UpdateJobContractTests {
    private UpdateJobRepository repository;
    private RescoreEventPublisher publisher;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        repository = mock(UpdateJobRepository.class);
        publisher = mock(RescoreEventPublisher.class);
        TransactionTemplate tx = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(mock(TransactionStatus.class));
            }
        };
        var service = new UpdateJobService(repository, tx, publisher);
        mvc = MockMvcBuilders.standaloneSetup(new UpdateJobController(service, new ObjectMapper())).build();
    }

    private static UpdateJobRepository.StoredJob existingJob() {
        return new UpdateJobRepository.StoredJob(
                2001L,
                "Backend Engineer",
                "Build APIs",
                "Cairo",
                true,
                new CreateJobRequest.Requirements(
                        List.of(new CreateJobRequest.Skill("java", 5, true)),
                        List.of("docker"),
                        new BigDecimal("3"),
                        "BACHELOR"
                ),
                new CreateJobRequest.Weights(
                        new BigDecimal("0.50"),
                        new BigDecimal("0.20"),
                        new BigDecimal("0.10"),
                        new BigDecimal("0.20")
                ),
                10,
                false,
                null,
                1
        );
    }

    @Test
    void scoringFieldUpdateBumpsVersionAndPublishesRescore() throws Exception {
        when(repository.findForUpdate(2001L)).thenReturn(Optional.of(existingJob()));

        mvc.perform(patch("/api/v1/jobs/2001")
                        .contentType("application/json")
                        .content("""
                                {"required_skills":[{"name":"python","weight":5,"must_have":true},{"name":"go","weight":4}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("updated"))
                .andExpect(jsonPath("$.job_id").value(2001))
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.rescoring").value(true));

        verify(repository).update(any());
        verify(publisher).publish(2001L, 2);
    }

    @Test
    void metadataOnlyUpdateKeepsVersionAndSkipsRescore() throws Exception {
        when(repository.findForUpdate(2001L)).thenReturn(Optional.of(existingJob()));

        mvc.perform(patch("/api/v1/jobs/2001")
                        .contentType("application/json")
                        .content("""
                                {"title":"Staff Backend Engineer","top_n":25,"blind_review":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("updated"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.rescoring").value(false));

        verify(repository).update(any());
        verifyNoInteractions(publisher);
    }

    @Test
    void rejectsJobIdMutationInvalidWeightsAndUnknownJob() throws Exception {
        mvc.perform(patch("/api/v1/jobs/2001")
                        .contentType("application/json")
                        .content("""
                                {"job_id":9999}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(patch("/api/v1/jobs/2001")
                        .contentType("application/json")
                        .content("""
                                {"weights":{"skills":0.9,"experience":0.5,"education":0.1,"text_similarity":0.1}}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("INVALID_WEIGHTS"));

        when(repository.findForUpdate(4040L)).thenReturn(Optional.empty());
        mvc.perform(patch("/api/v1/jobs/4040")
                        .contentType("application/json")
                        .content("""
                                {"title":"New Title"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
    }
}
