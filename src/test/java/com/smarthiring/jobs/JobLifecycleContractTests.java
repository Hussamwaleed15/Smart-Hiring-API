package com.smarthiring.jobs;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JobLifecycleContractTests {
    private JobLifecycleRepository repository;
    private JobLifecycleRedisCleaner redisCleaner;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        repository = mock(JobLifecycleRepository.class);
        redisCleaner = mock(JobLifecycleRedisCleaner.class);
        TransactionTemplate tx = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(mock(TransactionStatus.class));
            }
        };
        var service = new JobLifecycleService(repository, tx, redisCleaner);
        mvc = MockMvcBuilders.standaloneSetup(new JobLifecycleController(service)).build();
    }

    @Test
    void closesExistingJobIdempotentlyAndMarksRedisClosed() throws Exception {
        when(repository.closeJob(2001L)).thenReturn(true);

        mvc.perform(post("/api/v1/jobs/2001/close"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("closed"))
                .andExpect(jsonPath("$.job_id").value(2001));

        verify(redisCleaner).markClosed(2001L);
    }

    @Test
    void returnsNotFoundWhenClosingUnknownJob() throws Exception {
        when(repository.closeJob(9999L)).thenReturn(false);

        mvc.perform(post("/api/v1/jobs/9999/close"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));

        verifyNoInteractions(redisCleaner);
    }

    @Test
    void deletesJobAndReportsExactApplicationsDeletedCount() throws Exception {
        List<String> appIds = List.of("app-1", "app-2", "app-3");
        when(repository.deleteJob(2001L))
                .thenReturn(Optional.of(new JobLifecycleRepository.DeletedJobRecord(2001L, appIds)));

        mvc.perform(delete("/api/v1/jobs/2001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("deleted"))
                .andExpect(jsonPath("$.job_id").value(2001))
                .andExpect(jsonPath("$.applications_deleted").value(3));

        verify(redisCleaner).deleteJobData(2001L, appIds);
    }

    @Test
    void returnsNotFoundWhenDeletingUnknownJob() throws Exception {
        when(repository.deleteJob(8888L)).thenReturn(Optional.empty());

        mvc.perform(delete("/api/v1/jobs/8888"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));
    }
}
