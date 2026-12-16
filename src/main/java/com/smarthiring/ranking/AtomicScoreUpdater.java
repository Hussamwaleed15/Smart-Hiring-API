package com.smarthiring.ranking;

import java.time.Instant;

public interface AtomicScoreUpdater {

    AtomicScoreUpdateResult applyScoredApplication(RankedApplicationRecord record, Instant scoredAt);

    default AtomicScoreUpdateResult applyScoredApplication(RankedApplicationRecord record) {
        return applyScoredApplication(record, Instant.now());
    }

    String scriptSha1();
}
