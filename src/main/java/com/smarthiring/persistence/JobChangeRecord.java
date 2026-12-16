package com.smarthiring.persistence;

import java.time.OffsetDateTime;
import java.util.Set;

public record JobChangeRecord(
        long jobId,
        long seq,
        String type,
        String payloadJson,
        OffsetDateTime ts
) {
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "TOP_CHANGED",
            "DECISION_CHANGED",
            "JOB_UPDATED",
            "RESCORE_COMPLETED",
            "JOB_CLOSED"
    );

    public JobChangeRecord {
        if (seq < 1) {
            throw new IllegalArgumentException("seq must be >= 1");
        }
        if (type == null || !ALLOWED_TYPES.contains(type)) {
            throw new IllegalArgumentException("unsupported job_changes type: " + type);
        }
        if (payloadJson == null || payloadJson.isBlank()) {
            throw new IllegalArgumentException("payloadJson must not be blank");
        }
        ts = ts == null ? OffsetDateTime.now() : ts;
    }
}
