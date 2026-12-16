package com.smarthiring.applications;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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
        String jobKey = keySchema.job(jobId);
        redisTemplate.opsForHash().put(jobKey, "change_seq", String.valueOf(seq));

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
