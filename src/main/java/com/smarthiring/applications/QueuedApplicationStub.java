package com.smarthiring.applications;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record QueuedApplicationStub(
        String applicationId,
        long jobId,
        int jobVersion,
        String name,
        String email,
        String phone,
        String location,
        List<String> skills,
        Double yearsExperience,
        String education,
        Instant appliedAt
) {
    public QueuedApplicationStub {
        Objects.requireNonNull(applicationId, "applicationId must not be null");
        if (applicationId.isBlank()) {
            throw new IllegalArgumentException("applicationId must not be blank");
        }
        if (jobId <= 0) {
            throw new IllegalArgumentException("jobId must be positive");
        }
        if (jobVersion < 1) {
            throw new IllegalArgumentException("jobVersion must be >= 1");
        }
        Objects.requireNonNull(name, "name must not be null");
        Objects.requireNonNull(email, "email must not be null");
        Objects.requireNonNull(appliedAt, "appliedAt must not be null");
        skills = skills == null ? null : List.copyOf(skills);
    }
}
