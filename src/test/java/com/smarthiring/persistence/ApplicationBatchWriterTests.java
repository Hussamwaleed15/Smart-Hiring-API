package com.smarthiring.persistence;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApplicationBatchWriterTests {

    private static TransactionTemplate immediateTx() {
        return new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(mock(TransactionStatus.class));
            }
        };
    }

    @SuppressWarnings("unchecked")
    @Test
    void coalescesQueuedAndScoredRecordsKeepingHighestVersion() {
        var repo = mock(ApplicationPersistenceRepository.class);
        when(repo.upsertBatch(anyList())).thenAnswer(inv -> ((List<?>) inv.getArgument(0)).size());
        var writer = new ApplicationBatchWriter(repo, immediateTx(), 10);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        var queued = ApplicationWriteRecord.queued(
                "app-1", 2001L, "Sara Ali", "SARA@example.com", null, "Cairo",
                "Java Kafka", List.of("java"), new BigDecimal("5.0"), "MASTER", 1, now
        );
        var scoredV2 = ApplicationWriteRecord.scored(
                "app-1", 2001L, "Sara Ali", "sara@example.com", null, "Cairo",
                "Java Kafka", List.of("java"), new BigDecimal("5.0"), "MASTER",
                new BigDecimal("92.50"), """
                        {"skills":95,"experience":90,"education":100,"text_similarity":85}
                        """, List.of("java"), List.of(), false, 1, 2, now, now
        );
        var staleV1 = ApplicationWriteRecord.scored(
                "app-1", 2001L, "Sara Ali", "sara@example.com", null, "Cairo",
                "Java Kafka", List.of("java"), new BigDecimal("5.0"), "MASTER",
                new BigDecimal("70.00"), """
                        {"skills":70,"experience":70,"education":70,"text_similarity":70}
                        """, List.of("java"), List.of(), false, 1, 1, now, now
        );

        writer.enqueueApplication(queued);
        writer.enqueueApplication(scoredV2);
        writer.enqueueApplication(staleV1);

        int written = writer.flushApplications();
        assertThat(written).isEqualTo(1);

        ArgumentCaptor<List<ApplicationWriteRecord>> captor = ArgumentCaptor.forClass(List.class);
        verify(repo).upsertBatch(captor.capture());
        ApplicationWriteRecord saved = captor.getValue().get(0);
        assertThat(saved.email()).isEqualTo("sara@example.com");
        assertThat(saved.scoredVersion()).isEqualTo(2);
        assertThat(saved.score()).isEqualByComparingTo("92.50");
        assertThat(saved.cvSha256()).hasSize(64);
    }

    @Test
    void autoFlushesWhenBatchSizeThresholdIsReached() {
        var repo = mock(ApplicationPersistenceRepository.class);
        when(repo.insertJobChangesBatch(anyList())).thenReturn(2);
        var writer = new ApplicationBatchWriter(repo, immediateTx(), 2);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        writer.enqueueChange(new JobChangeRecord(2001L, 1L, "TOP_CHANGED", "{}", now));
        writer.enqueueChange(new JobChangeRecord(2001L, 2L, "JOB_UPDATED", "{}", now));

        verify(repo).insertJobChangesBatch(anyList());
    }

    @Test
    void validatesJobChangeTypeAndSequence() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        assertThatThrownBy(() -> new JobChangeRecord(2001L, 0L, "TOP_CHANGED", "{}", now))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JobChangeRecord(2001L, 1L, "INVALID_EVENT", "{}", now))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
