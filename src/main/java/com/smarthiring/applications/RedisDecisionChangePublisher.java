package com.smarthiring.applications;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.redis.RedisChangeFeedAppender;
import com.smarthiring.redis.RedisKeySchema;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public class RedisDecisionChangePublisher implements DecisionChangePublisher {

    private static final long MAX_CHANGES_CAP = 10_000L;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final RedisKeySchema keySchema;
    private final RedisChangeFeedAppender appender;

    public RedisDecisionChangePublisher(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this(redisTemplate, objectMapper, RedisKeySchema.DEFAULT);
    }

    public RedisDecisionChangePublisher(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            RedisKeySchema keySchema
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.keySchema = Objects.requireNonNull(keySchema, "keySchema must not be null");
        this.appender = new RedisChangeFeedAppender(redisTemplate, keySchema, objectMapper);
    }

    @Override
    public java.util.OptionalLong appendAtomically(
            long jobId,
            String applicationId,
            ApplicationDecision decision,
            Instant timestamp
    ) {
        try {
            String appKey = keySchema.application(applicationId);
            if (Boolean.TRUE.equals(redisTemplate.hasKey(appKey))) {
                redisTemplate.opsForHash().put(appKey, "decision", decision.name());
            }
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("application_id", applicationId);
            fields.put("decision", decision.name());
            return java.util.OptionalLong.of(appender.append(jobId, "DECISION_CHANGED", timestamp.toString(), fields));
        } catch (org.springframework.dao.DataAccessException unavailable) {
            return java.util.OptionalLong.empty();
        }
    }

    @Override
    public java.util.OptionalLong reserveSeq(long jobId) {
        try {
            Long next = redisTemplate.opsForHash().increment(keySchema.job(jobId), "change_seq", 1L);
            return next == null ? java.util.OptionalLong.empty() : java.util.OptionalLong.of(next);
        } catch (org.springframework.dao.DataAccessException unavailable) {
            return java.util.OptionalLong.empty();
        }
    }

    @Override
    public void syncDecisionAndPublish(
            long jobId,
            String applicationId,
            ApplicationDecision decision,
            long seq,
            Instant timestamp
    ) {
        String appKey = keySchema.application(applicationId);
        if (Boolean.TRUE.equals(redisTemplate.hasKey(appKey))) {
            redisTemplate.opsForHash().put(appKey, "decision", decision.name());
        }
        // Never move the shared counter backwards (the scoring Lua script increments the same field).
        String jobKey = keySchema.job(jobId);
        Object current = redisTemplate.opsForHash().get(jobKey, "change_seq");
        long currentSeq = 0L;
        try {
            currentSeq = current == null ? 0L : Long.parseLong(current.toString().trim());
        } catch (NumberFormatException ignored) {
            // treat as 0
        }
        if (seq > currentSeq) {
            redisTemplate.opsForHash().put(jobKey, "change_seq", String.valueOf(seq));
        }

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("seq", seq);
        event.put("type", "DECISION_CHANGED");
        event.put("ts", timestamp.toString());
        event.put("application_id", applicationId);
        event.put("decision", decision.name());

        String eventJson = toJson(event);
        String changesKey = keySchema.jobChanges(jobId);
        redisTemplate.opsForList().rightPush(changesKey, eventJson);
        redisTemplate.opsForList().trim(changesKey, -MAX_CHANGES_CAP, -1);
        redisTemplate.convertAndSend(keySchema.jobPubChannel(jobId), eventJson);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize DECISION_CHANGED event", e);
        }
    }
}
