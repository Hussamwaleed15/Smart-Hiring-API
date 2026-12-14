package com.smarthiring.messaging;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeyPartitioningTests {
    private static final int PARTITIONS = TopicCatalog.find(Topics.APPLICATIONS).partitions();

    @Test
    void theSameKeyAlwaysGivesTheSamePartition() {
        int first = KeyPartitioning.partitionFor("run1-2001-000042", PARTITIONS);
        for (int i = 0; i < 1000; i++) {
            assertEquals(first, KeyPartitioning.partitionFor("run1-2001-000042", PARTITIONS));
        }
    }

    @Test
    void thePartitionIsAlwaysInRange() {
        for (int i = 0; i < 10_000; i++) {
            int partition = KeyPartitioning.partitionFor(UUID.randomUUID().toString(), PARTITIONS);
            assertTrue(partition >= 0 && partition < PARTITIONS);
        }
    }

    @Test
    void applicationsOfOneHotJobSpreadOverAllPartitions() {
        Map<Integer, Integer> perPartition = new HashMap<>();
        int total = 24_000;
        for (int n = 0; n < total; n++) {
            perPartition.merge(KeyPartitioning.partitionFor("run1-2001-" + n, PARTITIONS), 1, Integer::sum);
        }
        assertEquals(PARTITIONS, perPartition.size(), "every partition receives work");
        double fair = (double) total / PARTITIONS;
        perPartition.values().forEach(count ->
                assertTrue(count > fair * 0.8 && count < fair * 1.2, "no partition is badly overloaded: " + count));
    }

    @Test
    void aNullKeyOrZeroPartitionsIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> KeyPartitioning.partitionFor(null, PARTITIONS));
        assertThrows(IllegalArgumentException.class, () -> KeyPartitioning.partitionFor("k", 0));
    }
}
