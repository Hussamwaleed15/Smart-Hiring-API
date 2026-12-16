package com.smarthiring.applications;

import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.system.SystemMetricsRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SingleApplicationServiceTests {

    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private ApplicationJobGuard jobGuard;
    private ApplicationDeduplicationStore dedupStore;
    private ApplicationEventPublisher publisher;
    private SystemMetricsRegistry metricsRegistry;
    private SingleApplicationService service;

    @BeforeEach
    void setUp() {
        jobGuard = mock(ApplicationJobGuard.class);
        dedupStore = mock(ApplicationDeduplicationStore.class);
        publisher = mock(ApplicationEventPublisher.class);
        metricsRegistry = new SystemMetricsRegistry(FIXED_CLOCK);
        service = new SingleApplicationService(
                new ApplicationJsonCodec(),
                jobGuard,
                dedupStore,
                publisher,
                metricsRegistry,
                FIXED_CLOCK
        );
    }

    @Test
    void submitAcceptsNewApplicationAndPublishesNormalizedKafkaMessage() {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 2, "OPEN", null));
        when(dedupStore.reserve(2001L, "sara.ali@example.com", "run1-2001-0001"))
                .thenReturn(EmailReservationStatus.RESERVED);

        ApplicationSubmissionRequest request = new ApplicationSubmissionRequest(
                "run1-2001-0001",
                new CandidateDto("  Sara Ali  ", "Sara.Ali@Example.com", "+2010", "Cairo"),
                "Python backend engineer with Kafka",
                List.of("python", "kafka"),
                new BigDecimal("5.5"),
                "MASTER",
                null
        );

        ApplicationAcceptedResponse response = service.submitRequest(2001L, request);

        assertThat(response.status()).isEqualTo("accepted");
        assertThat(response.applicationId()).isEqualTo("run1-2001-0001");
        assertThat(response.duplicate()).isNull();

        ArgumentCaptor<ApplicationMessage> msgCaptor = ArgumentCaptor.forClass(ApplicationMessage.class);
        verify(dedupStore).writeQueuedStub(any(QueuedApplicationStub.class));
        verify(publisher).publish(msgCaptor.capture());

        ApplicationMessage published = msgCaptor.getValue();
        assertThat(published.candidate().name()).isEqualTo("Sara Ali");
        assertThat(published.candidate().email()).isEqualTo("sara.ali@example.com");
        assertThat(published.skills()).containsExactly("python", "kafka");
        assertThat(published.yearsExperience()).isEqualTo(5.5);
        assertThat(published.education()).isEqualTo("MASTER");
        assertThat(metricsRegistry.snapshot(1).applicationsReceived()).isEqualTo(1L);
    }

    @Test
    void submitGeneratesUuidWhenApplicationIdOmittedAndPreservesNullSkills() {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(eq(2001L), eq("omar@example.com"), anyString()))
                .thenReturn(EmailReservationStatus.RESERVED);

        ApplicationSubmissionRequest request = new ApplicationSubmissionRequest(
                null,
                new CandidateDto("Omar Hassan", "omar@example.com", null, null),
                "Python developer",
                null,
                null,
                null,
                null
        );

        ApplicationAcceptedResponse response = service.submitRequest(2001L, request);

        assertThat(response.applicationId()).isNotBlank();
        ArgumentCaptor<ApplicationMessage> msgCaptor = ArgumentCaptor.forClass(ApplicationMessage.class);
        verify(publisher).publish(msgCaptor.capture());
        assertThat(msgCaptor.getValue().skills()).isNull();
    }

    @Test
    void submitReturnsDuplicateTrueOnIdempotentReplayWithoutRepublishing() {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "sara@example.com", "run1-2001-0001"))
                .thenReturn(EmailReservationStatus.IDEMPOTENT_REPLAY);

        ApplicationSubmissionRequest request = new ApplicationSubmissionRequest(
                "run1-2001-0001",
                new CandidateDto("Sara Ali", "sara@example.com", null, null),
                "Python developer",
                List.of(),
                BigDecimal.ZERO,
                "NONE",
                null
        );

        ApplicationAcceptedResponse response = service.submitRequest(2001L, request);

        assertThat(response.status()).isEqualTo("accepted");
        assertThat(response.duplicate()).isTrue();
        verify(dedupStore, never()).writeQueuedStub(any());
        verify(publisher, never()).publish(any());
        assertThat(metricsRegistry.snapshot(1).applicationsDuplicate()).isEqualTo(1L);
    }

    @Test
    void submitThrows409OnDuplicateEmailWithDifferentApplicationId() {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "sara@example.com", "run1-2001-0002"))
                .thenReturn(EmailReservationStatus.DUPLICATE_EMAIL);

        ApplicationSubmissionRequest request = new ApplicationSubmissionRequest(
                "run1-2001-0002",
                new CandidateDto("Sara Ali", "sara@example.com", null, null),
                "Python developer",
                null,
                null,
                null,
                null
        );

        assertThatThrownBy(() -> service.submitRequest(2001L, request))
                .isInstanceOf(ApplicationContractException.class)
                .extracting("errorCode")
                .isEqualTo(ApplicationErrorCode.DUPLICATE_APPLICATION);
        assertThat(metricsRegistry.snapshot(1).applicationsRejected()).isEqualTo(1L);
    }

    @Test
    void submitRollsBackStubAndReservationWhenKafkaPublishFails() {
        when(jobGuard.requireOpenJob(2001L)).thenReturn(new JobEligibilitySnapshot(2001L, 1, "OPEN", null));
        when(dedupStore.reserve(2001L, "sara@example.com", "run1-2001-0003"))
                .thenReturn(EmailReservationStatus.RESERVED);
        doThrow(new ApplicationContractException(ApplicationErrorCode.UNAVAILABLE, "kafka unavailable"))
                .when(publisher).publish(any());

        ApplicationSubmissionRequest request = new ApplicationSubmissionRequest(
                "run1-2001-0003",
                new CandidateDto("Sara Ali", "sara@example.com", null, null),
                "Python developer",
                null,
                null,
                null,
                null
        );

        assertThatThrownBy(() -> service.submitRequest(2001L, request))
                .isInstanceOf(ApplicationContractException.class)
                .extracting("errorCode")
                .isEqualTo(ApplicationErrorCode.UNAVAILABLE);

        verify(dedupStore).rollbackQueuedStub(2001L, "run1-2001-0003");
        verify(dedupStore).releaseReservation(2001L, "sara@example.com", "run1-2001-0003");
        assertThat(metricsRegistry.snapshot(1).applicationsReceived()).isEqualTo(0L);
        assertThat(metricsRegistry.snapshot(1).applicationsRejected()).isEqualTo(1L);
    }
}
