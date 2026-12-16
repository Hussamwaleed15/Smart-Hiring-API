package com.smarthiring.applications;

import com.smarthiring.redis.RedisKeySchema;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class RedisBackedApplicationJobGuard implements ApplicationJobGuard {
    private final StringRedisTemplate redisTemplate;
    private final RedisKeySchema keySchema;
    private final ObjectProvider<JdbcTemplate> jdbcTemplateProvider;
    private final Clock clock;

    public RedisBackedApplicationJobGuard(
            StringRedisTemplate redisTemplate,
            RedisKeySchema keySchema,
            ObjectProvider<JdbcTemplate> jdbcTemplateProvider,
            Clock clock
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.keySchema = Objects.requireNonNull(keySchema, "keySchema must not be null");
        this.jdbcTemplateProvider = Objects.requireNonNull(jdbcTemplateProvider, "jdbcTemplateProvider must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public JobEligibilitySnapshot requireOpenJob(long jobId) {
        if (jobId <= 0) {
            throw new ApplicationContractException(ApplicationErrorCode.JOB_NOT_FOUND, "job not found");
        }
        JobEligibilitySnapshot snapshot = loadFromRedis(jobId);
        if (snapshot == null) {
            snapshot = loadFromDatabase(jobId);
            if (snapshot != null) {
                warmRedisCache(snapshot);
            }
        }
        if (snapshot == null) {
            throw new ApplicationContractException(ApplicationErrorCode.JOB_NOT_FOUND, "job not found");
        }
        if (!snapshot.isOpenAt(clock.instant())) {
            throw new ApplicationContractException(ApplicationErrorCode.JOB_CLOSED, "job is closed");
        }
        return snapshot;
    }

    private JobEligibilitySnapshot loadFromRedis(long jobId) {
        try {
            HashOperations<String, Object, Object> hashOps = redisTemplate.opsForHash();
            Map<Object, Object> entries = hashOps.entries(keySchema.job(jobId));
            if (entries == null || entries.isEmpty()) {
                return null;
            }
            Object rawStatus = entries.get("status");
            if (rawStatus == null || rawStatus.toString().isBlank()) {
                return null;
            }
            int version = parseVersion(entries.get("version"));
            Instant closesAt = parseClosesAt(entries.get("closes_at"));
            return new JobEligibilitySnapshot(jobId, version, rawStatus.toString().trim(), closesAt);
        } catch (DataAccessException exception) {
            JobEligibilitySnapshot fallback = loadFromDatabase(jobId);
            if (fallback != null) {
                return fallback;
            }
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNAVAILABLE,
                    "job state store unavailable",
                    exception
            );
        }
    }

    private JobEligibilitySnapshot loadFromDatabase(long jobId) {
        JdbcTemplate jdbcTemplate = jdbcTemplateProvider.getIfAvailable();
        if (jdbcTemplate == null) {
            return null;
        }
        try {
            List<JobEligibilitySnapshot> rows = jdbcTemplate.query(
                    "SELECT status, version, closes_at FROM jobs WHERE job_id = ?",
                    (rs, rowNum) -> {
                        String status = rs.getString("status");
                        int version = Math.max(1, rs.getInt("version"));
                        Timestamp closesTs = rs.getTimestamp("closes_at");
                        Instant closesAt = closesTs == null ? null : closesTs.toInstant();
                        return new JobEligibilitySnapshot(jobId, version, status, closesAt);
                    },
                    jobId
            );
            return rows.isEmpty() ? null : rows.get(0);
        } catch (DataAccessException exception) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNAVAILABLE,
                    "database unavailable",
                    exception
            );
        }
    }

    private void warmRedisCache(JobEligibilitySnapshot snapshot) {
        try {
            Map<String, String> fields = new HashMap<>();
            fields.put("status", snapshot.status());
            fields.put("version", Integer.toString(snapshot.version()));
            if (snapshot.closesAt() != null) {
                fields.put("closes_at", snapshot.closesAt().toString());
            }
            redisTemplate.opsForHash().putAll(keySchema.job(snapshot.jobId()), fields);
            String idValue = Long.toString(snapshot.jobId());
            redisTemplate.opsForSet().add(keySchema.jobsIds(), idValue);
            if ("OPEN".equalsIgnoreCase(snapshot.status())) {
                redisTemplate.opsForSet().add(keySchema.jobsOpen(), idValue);
            }
        } catch (DataAccessException ignored) {
        }
    }

    private static int parseVersion(Object raw) {
        if (raw == null) {
            return 1;
        }
        try {
            return Math.max(1, Integer.parseInt(raw.toString().trim()));
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    private static Instant parseClosesAt(Object raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.toString().trim();
        if (text.isEmpty() || "null".equalsIgnoreCase(text)) {
            return null;
        }
        return ApplicationTimestampParser.parseUtc(text);
    }
}
