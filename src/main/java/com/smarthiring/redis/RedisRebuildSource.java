package com.smarthiring.redis;

import java.util.List;

/**
 * Extension point for future PostgreSQL-backed recovery providers that supply rebuildable
 * Redis key snapshots after cache loss or flush.
 */
@FunctionalInterface
public interface RedisRebuildSource {
    List<RedisRebuildEntry> loadEntries(RedisKeySchema keySchema);
}
