package com.smarthiring.ranking;

import java.util.Objects;

public record AtomicScoreUpdateResult(
        AtomicScoreUpdateStatus status,
        long changeSeq,
        boolean topChanged,
        String histogramBucket,
        String previousHistogramBucket
) {
    public AtomicScoreUpdateResult {
        Objects.requireNonNull(status, "status must not be null");
        if (changeSeq < 0) {
            throw new IllegalArgumentException("changeSeq must be >= 0");
        }
        histogramBucket = histogramBucket == null ? "" : histogramBucket;
        previousHistogramBucket = previousHistogramBucket == null ? "" : previousHistogramBucket;
    }

    public boolean wasApplied() {
        return status == AtomicScoreUpdateStatus.APPLIED_NEW
                || status == AtomicScoreUpdateStatus.APPLIED_RESCORE;
    }
}
