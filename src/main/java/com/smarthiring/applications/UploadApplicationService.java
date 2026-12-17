package com.smarthiring.applications;

import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.system.SystemMetricsRegistry;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public class UploadApplicationService {
    private final CvTextExtractor textExtractor;
    private final SingleApplicationService singleApplicationService;
    private final ApplicationJobGuard jobGuard;
    private final ApplicationDeduplicationStore deduplicationStore;
    private final StringRedisTemplate redisTemplate;
    private final RedisKeySchema keySchema;
    private final SystemMetricsRegistry metricsRegistry;
    private final Clock clock;

    public UploadApplicationService(
            CvTextExtractor textExtractor,
            SingleApplicationService singleApplicationService,
            ApplicationJobGuard jobGuard,
            ApplicationDeduplicationStore deduplicationStore,
            StringRedisTemplate redisTemplate,
            RedisKeySchema keySchema,
            SystemMetricsRegistry metricsRegistry,
            Clock clock
    ) {
        this.textExtractor = Objects.requireNonNull(textExtractor, "textExtractor must not be null");
        this.singleApplicationService = Objects.requireNonNull(singleApplicationService, "singleApplicationService must not be null");
        this.jobGuard = Objects.requireNonNull(jobGuard, "jobGuard must not be null");
        this.deduplicationStore = Objects.requireNonNull(deduplicationStore, "deduplicationStore must not be null");
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.keySchema = Objects.requireNonNull(keySchema, "keySchema must not be null");
        this.metricsRegistry = Objects.requireNonNull(metricsRegistry, "metricsRegistry must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    private volatile com.smarthiring.persistence.FailedApplicationRecorder failedRecorder;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setFailedRecorder(com.smarthiring.persistence.FailedApplicationRecorder failedRecorder) {
        this.failedRecorder = failedRecorder;
    }

    public ApplicationAcceptedResponse upload(long jobId, ApplicationUploadRequest metadata, byte[] fileBytes) {
        ApplicationContractValidator.validateUploadRequest(metadata);
        CvExtractionResult extraction = textExtractor.extract(
                metadata.fileName(),
                metadata.contentType(),
                fileBytes
        );

        if (extraction.readable()) {
            ApplicationSubmissionRequest request = new ApplicationSubmissionRequest(
                    metadata.applicationId(),
                    new CandidateDto(metadata.name(), metadata.email(), metadata.phone(), metadata.location()),
                    extraction.extractedText(),
                    null,
                    null,
                    null,
                    null
            );
            return singleApplicationService.submitRequest(jobId, request);
        }

        JobEligibilitySnapshot job = jobGuard.requireOpenJob(jobId);
        String applicationId = metadata.applicationId() != null && !metadata.applicationId().isBlank()
                ? metadata.applicationId().trim()
                : UUID.randomUUID().toString();
        String normalizedEmail = ApplicationContractValidator.normalizeEmail(metadata.email());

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

        writeFailedStub(job, applicationId, metadata.name().trim(), normalizedEmail, metadata.phone(), metadata.location());
        var recorder = failedRecorder;
        if (recorder != null) {
            recorder.persistFailed(job.jobId(), applicationId, metadata.name().trim(), normalizedEmail,
                    metadata.phone(), metadata.location(), job.version(), extraction.failureReason());
        }
        metricsRegistry.recordApplicationReceived();
        metricsRegistry.recordApplicationFailed();
        return ApplicationAcceptedResponse.accepted(applicationId);
    }

    private void writeFailedStub(
            JobEligibilitySnapshot job,
            String applicationId,
            String name,
            String email,
            String phone,
            String location
    ) {
        Instant now = clock.instant();
        try {
            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("application_id", applicationId);
            fields.put("job_id", Long.toString(job.jobId()));
            fields.put("job_version", Integer.toString(job.version()));
            fields.put("name", name);
            fields.put("email", email);
            if (phone != null) {
                fields.put("phone", phone);
            }
            if (location != null) {
                fields.put("location", location);
            }
            fields.put("skills", "[]");
            fields.put("years_experience", "0");
            fields.put("education", EducationLevel.NONE.name());
            fields.put("processing_status", ProcessingStatus.FAILED.name());
            fields.put("decision", ApplicationDecision.NEW.name());
            fields.put("knocked_out", "false");
            fields.put("applied_at", now.toString());
            hashOps.putAll(keySchema.application(applicationId), fields);
            String jobKey = keySchema.job(job.jobId());
            hashOps.increment(jobKey, "received", 1L);
            hashOps.increment(jobKey, "failed", 1L);
        } catch (DataAccessException exception) {
            deduplicationStore.releaseReservation(job.jobId(), email, applicationId);
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNAVAILABLE,
                    "redis unavailable",
                    exception
            );
        }
    }
}
