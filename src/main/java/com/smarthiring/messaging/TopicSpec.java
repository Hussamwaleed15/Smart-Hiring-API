package com.smarthiring.messaging;

/** One row of {@code kafka/topics.csv}. */
public record TopicSpec(String name, int partitions, int replicationFactor, long retentionMs, int maxMessageBytes) {
    public TopicSpec {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("topic name is required");
        }
        if (partitions < 1 || replicationFactor < 1 || retentionMs < 1 || maxMessageBytes < 1) {
            throw new IllegalArgumentException("topic settings must be positive: " + name);
        }
    }
}
