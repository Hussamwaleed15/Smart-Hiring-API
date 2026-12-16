package com.smarthiring.applications;

import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.messaging.Candidate;
import com.smarthiring.system.SystemMetricsRegistry;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public class SingleApplicationService {
    private final ApplicationJsonCodec jsonCodec;
    private final ApplicationJobGuard jobGuard;
    private final ApplicationDeduplicationStore deduplicationStore;
    private final ApplicationEventPublisher eventPublisher;
    private final SystemMetricsRegistry metricsRegistry;
    private final Clock clock;

    public SingleApplicationService(
            ApplicationJsonCodec jsonCodec,
            ApplicationJobGuard jobGuard,
            ApplicationDeduplicationStore deduplicationStore,
            ApplicationEventPublisher eventPublisher,
            SystemMetricsRegistry metricsRegistry,
            Clock clock
    ) {
        this.jsonCodec = Objects.requireNonNull(jsonCodec, "jsonCodec must not be null");
        this.jobGuard = Objects.requireNonNull(jobGuard, "jobGuard must not be null");
        this.deduplicationStore = Objects.requireNonNull(deduplicationStore, "deduplicationStore must not be null");
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
        this.metricsRegistry = Objects.requireNonNull(metricsRegistry, "metricsRegistry must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public ApplicationAcceptedResponse submitRawJson(long jobId, String rawJson) {
        ApplicationSubmissionRequest request = jsonCodec.readSingleSubmission(rawJson);
        return submitRequest(jobId, request);
    }

    public ApplicationAcceptedResponse submitRequest(long jobId, ApplicationSubmissionRequest request) {
        ApplicationContractValidator.validateSingleSubmission(request);
        JobEligibilitySnapshot job = jobGuard.requireOpenJob(jobId);

        String applicationId = request.applicationId() != null
                ? request.applicationId().trim()
                : UUID.randomUUID().toString();
        String normalizedEmail = ApplicationContractValidator.normalizeEmail(request.candidate().email());
        String trimmedName = request.candidate().name().trim();
        Instant receivedAt = clock.instant();
        Instant submittedAt = request.submittedAt() != null
                ? ApplicationTimestampParser.parseUtc(request.submittedAt())
                : receivedAt;

        EmailReservationStatus reservation = deduplicationStore.reserve(jobId, normalizedEmail, applicationId);
        if (reservation == EmailReservationStatus.IDEMPOTENT_REPLAY) {
            metricsRegistry.recordApplicationDuplicate();
            return ApplicationAcceptedResponse.duplicate(applicationId);
        }
        if (reservation == EmailReservationStatus.DUPLICATE_EMAIL) {
            metricsRegistry.recordApplicationRejected();
            throw new ApplicationContractException(
                    ApplicationErrorCode.DUPLICATE_APPLICATION,
                    "candidate email already applied to this job"
            );
        }

        List<String> declaredSkills = request.skills() == null ? null : List.copyOf(request.skills());
        Double yearsExperience = request.yearsExperience() == null ? null : request.yearsExperience().doubleValue();
        String education = request.education();

        ApplicationMessage message = new ApplicationMessage(
                applicationId,
                jobId,
                new Candidate(trimmedName, normalizedEmail, request.candidate().phone(), request.candidate().location()),
                request.cvText(),
                declaredSkills,
                yearsExperience,
                education,
                submittedAt,
                receivedAt
        );

        QueuedApplicationStub stub = new QueuedApplicationStub(
                applicationId,
                jobId,
                job.version(),
                trimmedName,
                normalizedEmail,
                request.candidate().phone(),
                request.candidate().location(),
                declaredSkills,
                yearsExperience,
                education,
                submittedAt
        );

        try {
            deduplicationStore.writeQueuedStub(stub);
            eventPublisher.publish(message);
        } catch (RuntimeException exception) {
            deduplicationStore.rollbackQueuedStub(jobId, applicationId);
            deduplicationStore.releaseReservation(jobId, normalizedEmail, applicationId);
            metricsRegistry.recordApplicationRejected();
            throw exception;
        }

        metricsRegistry.recordApplicationReceived();
        return ApplicationAcceptedResponse.accepted(applicationId);
    }
}
