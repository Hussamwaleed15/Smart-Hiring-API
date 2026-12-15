package com.smarthiring.system;

import java.time.Instant;
import java.util.List;

public record HealthReport(
        boolean healthy,
        Instant timestamp,
        List<String> unavailableDependencies
) {
}
