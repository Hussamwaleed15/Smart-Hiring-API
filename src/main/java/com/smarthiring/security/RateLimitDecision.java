package com.smarthiring.security;

public record RateLimitDecision(
        boolean allowed,
        long currentCount,
        long limit,
        long retryAfterSeconds
) {
    public static RateLimitDecision allow(long currentCount, long limit) {
        return new RateLimitDecision(true, currentCount, limit, 0L);
    }

    public static RateLimitDecision reject(long currentCount, long limit, long retryAfterSeconds) {
        return new RateLimitDecision(false, currentCount, limit, Math.max(1L, retryAfterSeconds));
    }
}
