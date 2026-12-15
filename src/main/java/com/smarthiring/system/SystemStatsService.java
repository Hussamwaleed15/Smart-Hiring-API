package com.smarthiring.system;

import com.smarthiring.redis.RedisKeySchema;
import org.springframework.data.redis.core.StringRedisTemplate;

public final class SystemStatsService {
    private final SystemMetricsRegistry metricsRegistry;
    private final StringRedisTemplate redisTemplate;
    private final RedisKeySchema keySchema;

    public SystemStatsService(
            SystemMetricsRegistry metricsRegistry,
            StringRedisTemplate redisTemplate,
            RedisKeySchema keySchema
    ) {
        this.metricsRegistry = metricsRegistry;
        this.redisTemplate = redisTemplate;
        this.keySchema = keySchema;
    }

    public SystemStatsResponse getStats() {
        long jobsCount = resolveJobsCount();
        return metricsRegistry.snapshot(jobsCount);
    }

    private long resolveJobsCount() {
        if (redisTemplate == null || keySchema == null) {
            return metricsRegistry.jobsCount();
        }
        try {
            Long size = redisTemplate.opsForSet().size(keySchema.jobsIds());
            if (size != null && size > 0L) {
                return size;
            }
        } catch (RuntimeException ignored) {
        }
        return metricsRegistry.jobsCount();
    }
}
