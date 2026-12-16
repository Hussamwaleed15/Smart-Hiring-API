package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.system.SystemMetricsRegistry;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class RedisChangeFeedRepository implements ChangeFeedRepository {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final RedisKeySchema keySchema;
    private final SystemMetricsRegistry metricsRegistry;

    public RedisChangeFeedRepository(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            SystemMetricsRegistry metricsRegistry
    ) {
        this(redisTemplate, objectMapper, RedisKeySchema.DEFAULT, metricsRegistry);
    }

    public RedisChangeFeedRepository(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            RedisKeySchema keySchema,
            SystemMetricsRegistry metricsRegistry
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.keySchema = Objects.requireNonNull(keySchema, "keySchema must not be null");
        this.metricsRegistry = metricsRegistry;
    }

    @Override
    public boolean jobExists(long jobId) {
        Boolean member = redisTemplate.opsForSet().isMember(keySchema.jobsIds(), String.valueOf(jobId));
        if (Boolean.TRUE.equals(member)) {
            return true;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(keySchema.job(jobId)));
    }

    @Override
    public ChangeFeedResponse fetchChanges(long jobId, long afterSeq, int limit, Set<String> types) {
        List<String> rawEvents = redisTemplate.opsForList().range(keySchema.jobChanges(jobId), 0, -1);
        return sliceEvents(jobId, rawEvents, afterSeq, limit, types, objectMapper);
    }

    @Override
    public JobStreamStats readJobStreamStats(long jobId) {
        List<Object> values = redisTemplate.opsForHash().multiGet(
                keySchema.job(jobId),
                List.of("received", "scored", "queued")
        );
        long received = parseLong(values, 0);
        long scored = parseLong(values, 1);
        long queued = parseLong(values, 2);
        if (queued == 0L && received > scored) {
            queued = received - scored;
        }
        double perSec = 0.0;
        if (metricsRegistry != null) {
            perSec = metricsRegistry.snapshot(metricsRegistry.jobsCount()).scoredPerSec();
        }
        return new JobStreamStats(received, scored, queued, perSec);
    }

    public static ChangeFeedResponse sliceEvents(
            long jobId,
            List<String> rawEvents,
            long afterSeq,
            int limit,
            Set<String> types,
            ObjectMapper objectMapper
    ) {
        if (rawEvents == null || rawEvents.isEmpty()) {
            return new ChangeFeedResponse(jobId, afterSeq, false, List.of());
        }

        List<JsonNode> parsed = new ArrayList<>(rawEvents.size());
        for (String raw : rawEvents) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            try {
                JsonNode node = objectMapper.readTree(raw);
                if (node != null && node.has("seq")) {
                    parsed.add(node);
                }
            } catch (Exception ignored) {
            }
        }
        if (parsed.isEmpty()) {
            return new ChangeFeedResponse(jobId, afterSeq, false, List.of());
        }

        long oldestSeq = parsed.get(0).path("seq").asLong(0L);
        boolean truncated = afterSeq > 0L && oldestSeq > afterSeq + 1L;

        List<JsonNode> matched = new ArrayList<>();
        long nextSeq = afterSeq;
        boolean filterTypes = types != null && !types.isEmpty();

        for (JsonNode event : parsed) {
            long seq = event.path("seq").asLong(0L);
            if (seq <= afterSeq) {
                continue;
            }
            String type = event.path("type").asText("");
            if (!filterTypes || types.contains(type)) {
                matched.add(event);
                nextSeq = seq;
                if (matched.size() >= limit) {
                    break;
                }
            } else {
                nextSeq = seq;
            }
        }

        return new ChangeFeedResponse(jobId, nextSeq, truncated, matched);
    }

    private static long parseLong(List<Object> values, int index) {
        if (values == null || index >= values.size() || values.get(index) == null) {
            return 0L;
        }
        try {
            return Long.parseLong(values.get(index).toString());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
