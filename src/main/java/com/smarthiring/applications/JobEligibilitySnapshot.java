package com.smarthiring.applications;

import java.time.Instant;
import java.util.Objects;

public record JobEligibilitySnapshot(
        long jobId,
        int version,
        String status,
        Instant closesAt
) {
    public JobEligibilitySnapshot {
        if (jobId <= 0) {
            throw new IllegalArgumentException("jobId must be positive");
        }
        if (version < 1) {
            throw new IllegalArgumentException("version must be >= 1");
        }
        Objects.requireNonNull(status, "status must not be null");
    }

    public boolean isOpenAt(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (!"OPEN".equalsIgnoreCase(status)) {
            return false;
        }
        return closesAt == null || now.isBefore(closesAt);
    }
}
