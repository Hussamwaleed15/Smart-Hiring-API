package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.smarthiring.redis.RedisKeySchema;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Restores Redis projections from PostgreSQL when Redis lost a job's data (e.g. the volume was recreated).
 *
 * <p>A normal Redis restart keeps everything (AOF, {@code appendfsync everysec}); this covers the data-loss case. For
 * every job in PostgreSQL whose Redis hash is missing it rebuilds the leaderboard and counters
 * ({@link LeaderboardRebuildService}), the one-application-per-e-mail index and the change feed from
 * {@code job_changes}. Runs once at startup and can be called again (idempotent per job).
 */
public class RedisRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(RedisRecoveryService.class);

    private final JdbcTemplate jdbc;
    private final StringRedisTemplate redis;
    private final RedisKeySchema keys;
    private final LeaderboardRebuildService rebuild;
    private final ObjectMapper mapper;

    public RedisRecoveryService(JdbcTemplate jdbc, StringRedisTemplate redis, RedisKeySchema keys,
                                LeaderboardRebuildService rebuild, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.keys = keys;
        this.rebuild = rebuild;
        this.mapper = mapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        try {
            int restored = recoverMissingJobs();
            if (restored > 0) {
                log.warn("restored {} job(s) into Redis from PostgreSQL", restored);
            }
        } catch (RuntimeException e) {
            log.error("startup Redis recovery failed; continuing", e);
        }
    }

    public int recoverMissingJobs() {
        List<Long> jobIds = jdbc.queryForList("SELECT job_id FROM jobs ORDER BY job_id", Long.class);
        int restored = 0;
        for (Long jobId : jobIds) {
            try {
                if (Boolean.TRUE.equals(redis.hasKey(keys.job(jobId)))) {
                    continue;
                }
                recoverJob(jobId);
                restored++;
            } catch (DataAccessException e) {
                log.warn("could not recover job {}", jobId, e);
            }
        }
        return restored;
    }

    public void recoverJob(long jobId) {
        rebuild.rebuildJob(jobId);

        // Job status/limits used by the ingestion guard.
        jdbc.query("SELECT status, top_n, blind_review FROM jobs WHERE job_id = ?", rs -> {
            redis.opsForHash().put(keys.job(jobId), "status", rs.getString("status"));
            redis.opsForHash().put(keys.job(jobId), "top_n", Integer.toString(rs.getInt("top_n")));
        }, jobId);

        // One application per e-mail per job.
        jdbc.query("SELECT email, application_id FROM applications WHERE job_id = ?",
                rs -> {
                    redis.opsForHash().putIfAbsent(keys.jobEmails(jobId), rs.getString("email"),
                            rs.getString("application_id"));
                }, jobId);

        // Change feed: the durable low-volume events, in sequence order.
        List<String> events = new ArrayList<>();
        jdbc.query("SELECT seq, type, payload::text AS payload, ts FROM job_changes WHERE job_id = ? ORDER BY seq "
                        + "DESC LIMIT 10000",
                rs -> {
                    try {
                        ObjectNode node = mapper.createObjectNode();
                        node.put("seq", rs.getLong("seq"));
                        node.put("type", rs.getString("type"));
                        node.put("ts", rs.getTimestamp("ts").toInstant().toString());
                        String payload = rs.getString("payload");
                        if (payload != null && !payload.isBlank()) {
                            var parsed = mapper.readTree(payload);
                            if (parsed.isObject()) {
                                node.setAll((ObjectNode) parsed);
                            }
                        }
                        events.add(0, mapper.writeValueAsString(node));
                    } catch (Exception e) {
                        log.warn("skipping unreadable job_changes row for job {}", jobId);
                    }
                }, jobId);
        String feed = keys.jobChanges(jobId);
        redis.delete(feed);
        if (!events.isEmpty()) {
            redis.opsForList().rightPushAll(feed, events);
        }
    }
}
