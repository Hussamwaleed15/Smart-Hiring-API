package com.smarthiring.applications;

import com.smarthiring.system.SystemMetricsRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BatchApplicationServiceTests {

    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");

    private ApplicationJobGuard jobGuard;
    private ApplicationDeduplicationStore dedupStore;
    private ApplicationEventPublisher publisher;
    private SystemMetricsRegistry metricsRegistry;
    private BatchApplicationService service;

    @BeforeEach
    void setUp() {
        jobGuard = mock(ApplicationJobGuard.class);
        dedupStore = mock(ApplicationDeduplicationStore.class);
        publisher = mock(ApplicationEventPublisher.class);
        Clock fixedClock = Clock.fixed(NOW, ZoneOffset.UTC);
        metricsRegistry = new SystemMetricsRegistry(fixedClock);
        service = new BatchApplicationService(
                new ApplicationJsonCodec(),
                jobGuard,
                dedupStore,
                publisher,
                metricsRegistry,
                fixedClock
        );
    }

    @Test
    void submitBatchPublishesValidItemsCountsDuplicatesAndReportsErrors() {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "ok@example.com", "b-1")).thenReturn(EmailReservationStatus.RESERVED);
        when(dedupStore.reserve(2001L, "replay@example.com", "b-2")).thenReturn(EmailReservationStatus.IDEMPOTENT_REPLAY);
        when(dedupStore.reserve(2001L, "dup@example.com", "b-3")).thenReturn(EmailReservationStatus.DUPLICATE_EMAIL);

        BatchApplicationRequest batch = new BatchApplicationRequest(List.of(
                new ApplicationSubmissionRequest("b-1", new CandidateDto("Ok", "ok@example.com", null, null), "Python", null, null, null, null),
                new ApplicationSubmissionRequest("b-2", new CandidateDto("Replay", "replay@example.com", null, null), "Python", null, null, null, null),
                new ApplicationSubmissionRequest("b-3", new CandidateDto("Dup", "dup@example.com", null, null), "Python", null, null, null, null),
                new ApplicationSubmissionRequest("b-4", new CandidateDto("Bad", "bad-email", null, null), "Python", null, null, null, null)
        ));

        BatchApplicationResponse response = service.submitBatch(2001L, batch, 500L);

        assertThat(response.status()).isEqualTo("accepted");
        assertThat(response.accepted()).isEqualTo(1);
        assertThat(response.duplicates()).isEqualTo(1);
        assertThat(response.rejected()).isEqualTo(2);
        assertThat(response.errors()).containsExactly(
                new BatchItemError(2, "DUPLICATE_APPLICATION"),
                new BatchItemError(3, "INVALID_EMAIL")
        );
        verify(publisher, times(1)).publish(any());
        assertThat(metricsRegistry.snapshot(1).applicationsReceived()).isEqualTo(1L);
        assertThat(metricsRegistry.snapshot(1).applicationsDuplicate()).isEqualTo(1L);
        assertThat(metricsRegistry.snapshot(1).applicationsRejected()).isEqualTo(2L);
    }

    @Test
    void submitBatchCapsReportedErrorsAtTen() {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        List<ApplicationSubmissionRequest> items = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            items.add(new ApplicationSubmissionRequest(
                    "bad-" + i,
                    new CandidateDto("User " + i, "invalid-email-" + i, null, null),
                    "CV text",
                    null,
                    null,
                    null,
                    null
            ));
        }

        BatchApplicationResponse response = service.submitBatch(2001L, new BatchApplicationRequest(items), 1000L);

        assertThat(response.accepted()).isEqualTo(0);
        assertThat(response.rejected()).isEqualTo(15);
        assertThat(response.errors()).hasSize(10);
        assertThat(response.errors().get(0).index()).isEqualTo(0);
        assertThat(response.errors().get(9).index()).isEqualTo(9);
    }

    @Test
    void submitBatchRejectsWholeRequestWhenOver1000ItemsOrJobClosed() {
        List<ApplicationSubmissionRequest> tooMany = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            tooMany.add(new ApplicationSubmissionRequest(
                    "a-" + i,
                    new CandidateDto("User", "u" + i + "@example.com", null, null),
                    "CV",
                    null,
                    null,
                    null,
                    null
            ));
        }

        assertThatThrownBy(() -> service.submitBatch(2001L, new BatchApplicationRequest(tooMany), 1000L))
                .isInstanceOf(ApplicationContractException.class)
                .extracting("errorCode")
                .isEqualTo(ApplicationErrorCode.BATCH_TOO_LARGE);

        when(jobGuard.requireOpenJob(2002L))
                .thenThrow(new ApplicationContractException(ApplicationErrorCode.JOB_CLOSED, "job is closed"));
        BatchApplicationRequest single = new BatchApplicationRequest(List.of(
                new ApplicationSubmissionRequest("a-1", new CandidateDto("User", "u@example.com", null, null), "CV", null, null, null, null)
        ));
        assertThatThrownBy(() -> service.submitBatch(2002L, single, 100L))
                .isInstanceOf(ApplicationContractException.class)
                .extracting("errorCode")
                .isEqualTo(ApplicationErrorCode.JOB_CLOSED);
    }
}
