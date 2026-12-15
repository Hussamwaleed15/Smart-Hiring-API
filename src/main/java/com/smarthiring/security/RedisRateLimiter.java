package com.smarthiring.security;

import com.smarthiring.redis.RedisKeySchema;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

public final class RedisRateLimiter implements RateLimiter {
    private static final String FIXED_WINDOW_LUA = """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl < 0 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
                ttl = tonumber(ARGV[1])
            end
            return {current, ttl}
            """;

    private final StringRedisTemplate redisTemplate;
    private final RedisKeySchema keySchema;
    private final int maxRequests;
    private final int windowSeconds;
    private final DefaultRedisScript<List> script;

    public RedisRateLimiter(
            StringRedisTemplate redisTemplate,
            RedisKeySchema keySchema,
            int maxRequests,
            int windowSeconds
    ) {
        if (maxRequests <= 0) {
            throw new IllegalArgumentException("maxRequests must be positive");
        }
        if (windowSeconds <= 0) {
            throw new IllegalArgumentException("windowSeconds must be positive");
        }
        this.redisTemplate = redisTemplate;
        this.keySchema = keySchema;
        this.maxRequests = maxRequests;
        this.windowSeconds = windowSeconds;
        this.script = new DefaultRedisScript<>();
        this.script.setScriptText(FIXED_WINDOW_LUA);
        this.script.setResultType(List.class);
    }

    @Override
    public RateLimitDecision tryAcquire(String clientIp) {
        String key = keySchema.prefix() + "ratelimit:apply:" + clientIp;
        long windowMillis = windowSeconds * 1000L;
        List<?> result = redisTemplate.execute(script, List.of(key), String.valueOf(windowMillis));
        if (result == null || result.size() < 2) {
            throw new IllegalStateException("Unexpected Redis rate limiter script result");
        }
        long current = ((Number) result.get(0)).longValue();
        long ttlMillis = ((Number) result.get(1)).longValue();
        if (current <= maxRequests) {
            return RateLimitDecision.allow(current, maxRequests);
        }
        long retryAfter = ttlMillis <= 0 ? windowSeconds : Math.max(1L, (ttlMillis + 999L) / 1000L);
        return RateLimitDecision.reject(current, maxRequests, retryAfter);
    }
}
