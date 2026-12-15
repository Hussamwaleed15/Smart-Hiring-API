package com.smarthiring.system;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

public final class SystemHealthService {
    private final List<DependencyHealthCheck> checks;
    private final Clock clock;

    public SystemHealthService(List<DependencyHealthCheck> checks, Clock clock) {
        this.checks = List.copyOf(checks);
        this.clock = clock;
    }

    public HealthReport check() {
        List<String> unavailable = new ArrayList<>();
        for (DependencyHealthCheck check : checks) {
            boolean healthy;
            try {
                healthy = check.isHealthy();
            } catch (RuntimeException ex) {
                healthy = false;
            }
            if (!healthy) {
                unavailable.add(check.name());
            }
        }
        return new HealthReport(unavailable.isEmpty(), clock.instant(), List.copyOf(unavailable));
    }
}
