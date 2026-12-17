package com.smarthiring.persistence;

import com.smarthiring.redis.RedisKeySchema;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Records an accepted application that cannot be scored (unreadable CV file, or a Kafka message that keeps failing)
 * as {@code FAILED} in both Redis and PostgreSQL, so route 9, route 10 and the route-15 funnel agree and nothing
 * accepted with 202 disappears silently.
 */
public class FailedApplicationRecorder {

    public static final String UNREADABLE_CV_PLACEHOLDER = "[cv could not be processed]";
    private static final Logger log = LoggerFactory.getLogger(FailedApplicationRecorder.class);

    private final StringRedisTemplate redis;
    private final RedisKeySchema keys;
    private final ApplicationBatchWriter writer;
    private final Clock clock;

    public FailedApplicationRecorder(StringRedisTemplate redis, RedisKeySchema keys, ApplicationBatchWriter writer,
                                     Clock clock) {
        this.redis = redis;
        this.keys = keys;
        this.writer = writer;
        this.clock = clock;
    }

    /** PostgreSQL row only (the caller already wrote the Redis stub). */
    public void persistFailed(long jobId, String applicationId, String name, String email, String phone,
                              String location, int jobVersion, String reason) {
        try {
            writer.enqueueApplication(ApplicationWriteRecord.failed(applicationId, jobId, name, email, phone,
                    location, jobVersion, OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC)));
            writer.flushApplications();
        } catch (RuntimeException e) {
            log.warn("could not persist FAILED application {} for job {} ({})", applicationId, jobId, reason, e);
        }
    }

    /** Redis + PostgreSQL: used when scoring gave up on a message that had been accepted and queued. */
    public void markScoringFailed(long jobId, String applicationId, String name, String email, String phone,
                                  String location, int jobVersion, String reason) {
        try {
            String appKey = keys.application(applicationId);
            Object status = redis.opsForHash().get(appKey, "processing_status");
            if (!"SCORED".equals(status) && !"FAILED".equals(status)) {
                redis.opsForHash().put(appKey, "processing_status", "FAILED");
                redis.opsForHash().put(appKey, "failure_reason", reason == null ? "scoring failed" : reason);
                String jobKey = keys.job(jobId);
                redis.opsForHash().increment(jobKey, "failed", 1L);
                Object queued = redis.opsForHash().get(jobKey, "queued");
                if (queued != null && Long.parseLong(queued.toString()) > 0) {
                    redis.opsForHash().increment(jobKey, "queued", -1L);
                }
            }
        } catch (DataAccessException | NumberFormatException e) {
            log.warn("could not mark application {} FAILED in redis", applicationId, e);
        }
        persistFailed(jobId, applicationId, name, email, phone, location, jobVersion, reason);
    }

    static List<String> noSkills() {
        return List.of();
    }
}
