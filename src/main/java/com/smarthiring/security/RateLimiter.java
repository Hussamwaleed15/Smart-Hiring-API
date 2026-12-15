package com.smarthiring.security;

public interface RateLimiter {
    RateLimitDecision tryAcquire(String clientIp);
}
