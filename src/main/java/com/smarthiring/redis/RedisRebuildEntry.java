package com.smarthiring.redis;

import java.time.Duration;
import java.util.Map;
import java.util.Set;

/**
 * Infrastructure-only representation of a rebuildable Redis entry supplied by a durable source
 * (such as PostgreSQL in downstream recovery workflows).
 */
public sealed interface RedisRebuildEntry permits
        RedisRebuildEntry.HashEntry,
        RedisRebuildEntry.SetEntry,
        RedisRebuildEntry.StringEntry {

    String key();

    Duration ttl();

    record HashEntry(String key, Map<String, String> fields, Duration ttl) implements RedisRebuildEntry {
        public HashEntry {
            requireKey(key);
            fields = fields == null ? Map.of() : Map.copyOf(fields);
        }
    }

    record SetEntry(String key, Set<String> members, Duration ttl) implements RedisRebuildEntry {
        public SetEntry {
            requireKey(key);
            members = members == null ? Set.of() : Set.copyOf(members);
        }
    }

    record StringEntry(String key, String value, Duration ttl) implements RedisRebuildEntry {
        public StringEntry {
            requireKey(key);
            if (value == null) {
                throw new IllegalArgumentException("StringEntry value must not be null");
            }
        }
    }

    private static void requireKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Redis key must not be blank");
        }
    }
}
