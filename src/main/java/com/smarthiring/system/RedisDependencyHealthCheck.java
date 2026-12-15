package com.smarthiring.system;

import com.smarthiring.redis.RedisHealthProbe;

public final class RedisDependencyHealthCheck implements DependencyHealthCheck {
    private final RedisHealthProbe redisHealthProbe;

    public RedisDependencyHealthCheck(RedisHealthProbe redisHealthProbe) {
        this.redisHealthProbe = redisHealthProbe;
    }

    @Override
    public String name() {
        return "redis";
    }

    @Override
    public boolean isHealthy() {
        return redisHealthProbe != null && redisHealthProbe.isHealthy();
    }
}
