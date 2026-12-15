package com.smarthiring.redis;

import java.time.Duration;

/** Outcome summary of a Redis rebuild execution. */
public record RedisRebuildResult(int keysRestored, int keysSkipped, Duration elapsed) {}
