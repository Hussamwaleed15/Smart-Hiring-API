package com.smarthiring.redis;

import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Properties;

/**
 * On-demand Redis health and persistence probe. Never invoked automatically at context startup.
 */
public class RedisHealthProbe {
    private final StringRedisTemplate redisTemplate;

    public RedisHealthProbe(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public String ping() {
        return redisTemplate.execute((RedisCallback<String>) RedisConnection::ping);
    }

    public boolean isHealthy() {
        try {
            return "PONG".equalsIgnoreCase(ping());
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public boolean aofEnabled() {
        Properties props = redisTemplate.execute(
                (RedisCallback<Properties>) connection -> connection.serverCommands().getConfig("appendonly"));
        return props != null && "yes".equalsIgnoreCase(props.getProperty("appendonly"));
    }
}
