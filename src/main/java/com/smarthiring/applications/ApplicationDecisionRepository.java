package com.smarthiring.applications;

import java.time.Instant;
import java.util.Optional;

public interface ApplicationDecisionRepository {

    Optional<DecisionTarget> updateDecision(String applicationId, ApplicationDecision decision, String note);

    long recordDecisionChange(long jobId, String applicationId, ApplicationDecision decision, Instant timestamp);

    record DecisionTarget(
            String applicationId,
            long jobId,
            ApplicationDecision previousDecision,
            ApplicationDecision newDecision
    ) {
    }
}
