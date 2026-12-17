package com.smarthiring.applications;

import java.time.Instant;

public interface DecisionChangePublisher {

    /**
     * Reserves the next change-feed sequence number from the same counter the scoring Lua script uses
     * ({@code job:{id}.change_seq} in Redis), so every event of a job shares one strictly increasing sequence.
     * Empty when unavailable; the caller then falls back to the PostgreSQL counter.
     */
    default java.util.OptionalLong reserveSeq(long jobId) {
        return java.util.OptionalLong.empty();
    }

    /**
     * Preferred path: updates the cached decision and appends + publishes the DECISION_CHANGED event with a newly
     * reserved sequence number in one atomic step, so no other event can be appended between reserving the number and
     * appending this event. Returns the number used (the caller then stores the event durably under it), or empty if
     * this publisher cannot do that (the caller then uses {@link #reserveSeq} + {@link #syncDecisionAndPublish}).
     */
    default java.util.OptionalLong appendAtomically(
            long jobId,
            String applicationId,
            ApplicationDecision decision,
            Instant timestamp
    ) {
        return java.util.OptionalLong.empty();
    }


    void syncDecisionAndPublish(
            long jobId,
            String applicationId,
            ApplicationDecision decision,
            long seq,
            Instant timestamp
    );
}
