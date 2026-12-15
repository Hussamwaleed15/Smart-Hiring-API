package com.smarthiring.redis;

import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Infrastructure hook that replays rebuildable entries from a durable {@link RedisRebuildSource}
 * (e.g., PostgreSQL) into Redis. Contains no ranking formulas or business Lua scripts.
 */
public class RedisRebuildHook {
    private final StringRedisTemplate redisTemplate;

    public RedisRebuildHook(StringRedisTemplate redisTemplate) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
    }

    public RedisRebuildResult rebuild(RedisRebuildSource source, RedisKeySchema keySchema) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(keySchema, "keySchema must not be null");

        Instant started = Instant.now();
        List<RedisRebuildEntry> entries = source.loadEntries(keySchema);
        int restored = 0;
        int skipped = 0;

        for (RedisRebuildEntry entry : entries) {
            if (entry instanceof RedisRebuildEntry.HashEntry hash) {
                if (hash.fields().isEmpty()) {
                    skipped++;
                    continue;
                }
                redisTemplate.opsForHash().putAll(hash.key(), hash.fields());
                applyTtl(hash.key(), hash.ttl());
                restored++;
            } else if (entry instanceof RedisRebuildEntry.SetEntry set) {
                if (set.members().isEmpty()) {
                    skipped++;
                    continue;
                }
                redisTemplate.opsForSet().add(set.key(), set.members().toArray(String[]::new));
                applyTtl(set.key(), set.ttl());
                restored++;
            } else if (entry instanceof RedisRebuildEntry.StringEntry str) {
                if (str.ttl() != null && !str.ttl().isZero() && !str.ttl().isNegative()) {
                    redisTemplate.opsForValue().set(str.key(), str.value(), str.ttl());
                } else {
                    redisTemplate.opsForValue().set(str.key(), str.value());
                }
                restored++;
            }
        }

        return new RedisRebuildResult(restored, skipped, Duration.between(started, Instant.now()));
    }

    private void applyTtl(String key, Duration ttl) {
        if (ttl != null && !ttl.isZero() && !ttl.isNegative()) {
            redisTemplate.expire(key, ttl);
        }
    }
}
