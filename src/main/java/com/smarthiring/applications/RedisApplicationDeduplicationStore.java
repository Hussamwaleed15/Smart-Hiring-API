package com.smarthiring.applications;

import com.smarthiring.redis.RedisKeySchema;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public class RedisApplicationDeduplicationStore implements ApplicationDeduplicationStore {
    private final StringRedisTemplate redisTemplate;
    private final RedisKeySchema keySchema;
    private final ApplicationJsonCodec jsonCodec;

    public RedisApplicationDeduplicationStore(
            StringRedisTemplate redisTemplate,
            RedisKeySchema keySchema,
            ApplicationJsonCodec jsonCodec
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.keySchema = Objects.requireNonNull(keySchema, "keySchema must not be null");
        this.jsonCodec = Objects.requireNonNull(jsonCodec, "jsonCodec must not be null");
    }

    @Override
    public EmailReservationStatus reserve(long jobId, String normalizedEmail, String applicationId) {
        Objects.requireNonNull(normalizedEmail, "normalizedEmail must not be null");
        Objects.requireNonNull(applicationId, "applicationId must not be null");
        try {
            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            Object existingJobId = hashOps.get(keySchema.application(applicationId), "job_id");
            if (existingJobId != null && Long.toString(jobId).equals(existingJobId.toString())) {
                return EmailReservationStatus.IDEMPOTENT_REPLAY;
            }
            String emailsKey = keySchema.jobEmails(jobId);
            Boolean acquired = hashOps.putIfAbsent(emailsKey, normalizedEmail, applicationId);
            if (Boolean.TRUE.equals(acquired)) {
                return EmailReservationStatus.RESERVED;
            }
            Object existingApplicationId = hashOps.get(emailsKey, normalizedEmail);
            if (existingApplicationId != null && applicationId.equals(existingApplicationId.toString())) {
                return EmailReservationStatus.IDEMPOTENT_REPLAY;
            }
            return EmailReservationStatus.DUPLICATE_EMAIL;
        } catch (DataAccessException exception) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNAVAILABLE,
                    "redis unavailable",
                    exception
            );
        }
    }

    @Override
    public void releaseReservation(long jobId, String normalizedEmail, String applicationId) {
        try {
            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            String emailsKey = keySchema.jobEmails(jobId);
            Object current = hashOps.get(emailsKey, normalizedEmail);
            if (current != null && applicationId.equals(current.toString())) {
                hashOps.delete(emailsKey, normalizedEmail);
            }
        } catch (DataAccessException ignored) {
        }
    }

    @Override
    public void writeQueuedStub(QueuedApplicationStub stub) {
        Objects.requireNonNull(stub, "stub must not be null");
        try {
            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("application_id", stub.applicationId());
            fields.put("job_id", Long.toString(stub.jobId()));
            fields.put("job_version", Integer.toString(stub.jobVersion()));
            fields.put("name", stub.name());
            fields.put("email", stub.email());
            if (stub.phone() != null) {
                fields.put("phone", stub.phone());
            }
            if (stub.location() != null) {
                fields.put("location", stub.location());
            }
            fields.put("skills", jsonCodec.writeJson(stub.skills() == null ? java.util.List.of() : stub.skills()));
            fields.put("years_experience", stub.yearsExperience() == null ? "0" : Double.toString(stub.yearsExperience()));
            fields.put("education", stub.education() == null ? EducationLevel.NONE.name() : stub.education());
            fields.put("processing_status", ProcessingStatus.QUEUED.name());
            fields.put("decision", ApplicationDecision.NEW.name());
            fields.put("knocked_out", "false");
            fields.put("applied_at", stub.appliedAt().toString());
            hashOps.putAll(keySchema.application(stub.applicationId()), fields);
            String jobKey = keySchema.job(stub.jobId());
            hashOps.increment(jobKey, "received", 1L);
            hashOps.increment(jobKey, "queued", 1L);
        } catch (DataAccessException exception) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNAVAILABLE,
                    "redis unavailable",
                    exception
            );
        }
    }

    @Override
    public void rollbackQueuedStub(long jobId, String applicationId) {
        try {
            Boolean deleted = redisTemplate.delete(keySchema.application(applicationId));
            if (Boolean.TRUE.equals(deleted)) {
                HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
                String jobKey = keySchema.job(jobId);
                hashOps.increment(jobKey, "received", -1L);
                hashOps.increment(jobKey, "queued", -1L);
            }
        } catch (DataAccessException ignored) {
        }
    }
}
