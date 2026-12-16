package com.smarthiring.applications;

import java.time.Instant;

public interface DecisionChangePublisher {

    void syncDecisionAndPublish(
            long jobId,
            String applicationId,
            ApplicationDecision decision,
            long seq,
            Instant timestamp
    );
}
