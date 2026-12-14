package com.smarthiring.messaging;

import org.apache.kafka.common.utils.Utils;

import java.nio.charset.StandardCharsets;

/**
 * The partition Kafka's default producer picks for a key: murmur2 hash of the UTF-8 bytes, modulo the
 * number of partitions. The same key always lands in the same partition, and different keys spread evenly.
 */
public final class KeyPartitioning {
    private KeyPartitioning() {
    }

    public static int partitionFor(String key, int partitions) {
        if (key == null || partitions < 1) {
            throw new IllegalArgumentException("key is required and partitions must be positive");
        }
        return Utils.toPositive(Utils.murmur2(key.getBytes(StandardCharsets.UTF_8))) % partitions;
    }
}
