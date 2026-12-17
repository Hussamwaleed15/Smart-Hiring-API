package com.smarthiring.ranking;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.redis.RedisChangeFeedAppender;
import com.smarthiring.redis.RedisKeySchema;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Single entry point for low-volume change events (JOB_UPDATED, JOB_CLOSED, RESCORE_COMPLETED).
 *
 * <p>The sequence number is reserved from the same Redis counter ({@code job:{id}.change_seq}) the scoring Lua script
 * uses, so every event of a job shares one strictly increasing sequence. Reserving the number and appending to the
 * Redis feed / publishing for SSE is one atomic script; the event is then stored durably in {@code job_changes} with PostgreSQL's high-water mark kept in step, so the
 * feed can be rebuilt after a Redis loss. If Redis is unavailable the PostgreSQL counter is used and the event is still
 * stored durably (it becomes visible after the Redis feed is rebuilt).
 */
public class JobChangeEmitter {

    private static final Logger log = LoggerFactory.getLogger(JobChangeEmitter.class);
    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;
    private final RedisKeySchema keys;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final RedisChangeFeedAppender appender;

    public JobChangeEmitter(StringRedisTemplate redis, JdbcTemplate jdbc, RedisKeySchema keys, ObjectMapper mapper,
                            Clock clock) {
        this.redis = redis;
        this.jdbc = jdbc;
        this.keys = keys;
        this.mapper = mapper;
        this.clock = clock;
        this.appender = new RedisChangeFeedAppender(redis, keys, mapper);
    }

    /** @return the sequence number assigned to the event, or -1 if it could not be recorded anywhere */
    public long emit(long jobId, String type, Map<String, Object> fields) {
        Instant now = clock.instant();
        Long seq = null;
        boolean redisOk = false;
        try {
            // Reserve the number and append/publish the event atomically (see RedisChangeFeedAppender).
            seq = appender.append(jobId, type, now.toString(), fields);
            redisOk = true;
        } catch (DataAccessException unavailable) {
            log.warn("redis unavailable while emitting {} for job {}; falling back to PostgreSQL sequence", type, jobId);
        }

        try {
            if (redisOk) {
                jdbc.update("UPDATE jobs SET change_seq = GREATEST(change_seq, ?), updated_at = ? WHERE job_id = ?",
                        seq, Timestamp.from(now), jobId);
            } else {
                List<Long> next = jdbc.queryForList(
                        "UPDATE jobs SET change_seq = change_seq + 1, updated_at = ? WHERE job_id = ? RETURNING change_seq",
                        Long.class, Timestamp.from(now), jobId);
                if (next.isEmpty()) {
                    return -1; // job no longer exists
                }
                seq = next.get(0);
            }
        } catch (DataAccessException dbError) {
            log.warn("could not advance PostgreSQL change_seq for job {}", jobId, dbError);
        }
        if (seq == null) {
            return -1;
        }

        Map<String, Object> payload = new LinkedHashMap<>(fields == null ? Map.of() : fields);

        try {
            jdbc.update("INSERT INTO job_changes (job_id, seq, type, payload, ts) "
                            + "SELECT ?, ?, ?, CAST(? AS jsonb), ? WHERE EXISTS (SELECT 1 FROM jobs WHERE job_id = ?) "
                            + "ON CONFLICT (job_id, seq) DO NOTHING",
                    jobId, seq, type, toJson(payload), Timestamp.from(now), jobId);
        } catch (DataAccessException dbError) {
            log.warn("could not persist {} #{} for job {}", type, seq, jobId, dbError);
        }

        return seq;
    }

    private String toJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("could not serialise change event", e);
        }
    }
}
