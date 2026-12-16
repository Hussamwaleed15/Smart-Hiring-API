package com.smarthiring.applications;

import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.messaging.Candidate;
import com.smarthiring.system.SystemMetricsRegistry;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public class BatchApplicationService {
    private final ApplicationJsonCodec jsonCodec;
    private final ApplicationJobGuard jobGuard;
    private final ApplicationDeduplicationStore deduplicationStore;
    private final ApplicationEventPublisher eventPublisher;
    private final SystemMetricsRegistry metricsRegistry;
    private final Clock clock;

    public BatchApplicationService(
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

    public BatchApplicationResponse submitRawBatch(long jobId, String rawJson, long bodySizeBytes) {
        if (bodySizeBytes > ApplicationLimits.BATCH_MAX_BODY_BYTES) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.BATCH_TOO_LARGE,
                    "batch request body exceeds 20 MB limit"
            );
        }
        BatchApplicationRequest batch = jsonCodec.readBatchSubmission(rawJson);
        return submitBatch(jobId, batch, bodySizeBytes);
    }

    public BatchApplicationResponse submitBatch(long jobId, BatchApplicationRequest batch, long bodySizeBytes) {
        ApplicationContractValidator.validateBatchRequest(batch, bodySizeBytes);
        JobEligibilitySnapshot job = jobGuard.requireOpenJob(jobId);

        int accepted = 0;
        int duplicates = 0;
        int rejected = 0;
        List<BatchItemError> errors = new ArrayList<>();
        List<ApplicationSubmissionRequest> items = batch.applications();
        Instant receivedAt = clock.instant();

        for (int index = 0; index < items.size(); index++) {
            ApplicationSubmissionRequest item = items.get(index);
            try {
                ApplicationContractValidator.validateSingleSubmission(item);
            } catch (ApplicationContractException exception) {
                rejected++;
                metricsRegistry.recordApplicationRejected();
                addErrorIfUnderCap(errors, index, exception.errorCode());
                continue;
            }

            String applicationId = item.applicationId() != null
                    ? item.applicationId().trim()
                    : UUID.randomUUID().toString();
            String normalizedEmail = ApplicationContractValidator.normalizeEmail(item.candidate().email());
            String trimmedName = item.candidate().name().trim();
            Instant submittedAt = item.submittedAt() != null
                    ? ApplicationTimestampParser.parseUtc(item.submittedAt())
                    : receivedAt;

            EmailReservationStatus reservation;
            try {
                reservation = deduplicationStore.reserve(jobId, normalizedEmail, applicationId);
            } catch (ApplicationContractException exception) {
                rejected++;
                metricsRegistry.recordApplicationRejected();
                addErrorIfUnderCap(errors, index, exception.errorCode());
                continue;
            }

            if (reservation == EmailReservationStatus.IDEMPOTENT_REPLAY) {
                duplicates++;
                metricsRegistry.recordApplicationDuplicate();
                continue;
            }
            if (reservation == EmailReservationStatus.DUPLICATE_EMAIL) {
                rejected++;
                metricsRegistry.recordApplicationRejected();
                addErrorIfUnderCap(errors, index, ApplicationErrorCode.DUPLICATE_APPLICATION);
                continue;
            }

            List<String> declaredSkills = item.skills() == null ? null : List.copyOf(item.skills());
            Double yearsExperience = item.yearsExperience() == null ? null : item.yearsExperience().doubleValue();
            String education = item.education();

            ApplicationMessage message = new ApplicationMessage(
                    applicationId,
                    jobId,
                    new Candidate(trimmedName, normalizedEmail, item.candidate().phone(), item.candidate().location()),
                    item.cvText(),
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
                    item.candidate().phone(),
                    item.candidate().location(),
                    declaredSkills,
                    yearsExperience,
                    education,
                    submittedAt
            );

            try {
                deduplicationStore.writeQueuedStub(stub);
                eventPublisher.publish(message);
                accepted++;
            } catch (ApplicationContractException exception) {
                deduplicationStore.rollbackQueuedStub(jobId, applicationId);
                deduplicationStore.releaseReservation(jobId, normalizedEmail, applicationId);
                rejected++;
                metricsRegistry.recordApplicationRejected();
                addErrorIfUnderCap(errors, index, exception.errorCode());
            } catch (RuntimeException exception) {
                deduplicationStore.rollbackQueuedStub(jobId, applicationId);
                deduplicationStore.releaseReservation(jobId, normalizedEmail, applicationId);
                rejected++;
                metricsRegistry.recordApplicationRejected();
                addErrorIfUnderCap(errors, index, ApplicationErrorCode.UNAVAILABLE);
            }
        }

        if (accepted > 0) {
            metricsRegistry.recordApplicationReceived(accepted);
        }
        return BatchApplicationResponse.accepted(accepted, duplicates, rejected, errors);
    }

    private static void addErrorIfUnderCap(List<BatchItemError> errors, int index, ApplicationErrorCode code) {
        if (errors.size() < ApplicationLimits.BATCH_MAX_REPORTED_ERRORS) {
            errors.add(BatchItemError.of(index, code));
        }
    }
}
