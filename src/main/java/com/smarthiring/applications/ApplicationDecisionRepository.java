package com.smarthiring.applications;

import java.time.Instant;
import java.util.Optional;

public interface ApplicationDecisionRepository {

    Optional<DecisionTarget> updateDecision(String applicationId, ApplicationDecision decision, String note);

    long recordDecisionChange(long jobId, String applicationId, ApplicationDecision decision, Instant timestamp);

    /** Records the change with a sequence number already reserved in the shared feed counter (when non-null). */
    default long recordDecisionChange(long jobId, String applicationId, ApplicationDecision decision, Instant timestamp,
                                      Long reservedSeq) {
        return recordDecisionChange(jobId, applicationId, decision, timestamp);
    }

    record DecisionTarget(
            String applicationId,
            long jobId,
            ApplicationDecision previousDecision,
            ApplicationDecision newDecision
    ) {
    }
}
