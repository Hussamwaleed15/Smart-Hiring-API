package com.smarthiring.ranking;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

public final class ScoreHistogramBucket {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final List<String> ALL_BUCKETS = List.of(
            "0-10",
            "10-20",
            "20-30",
            "30-40",
            "40-50",
            "50-60",
            "60-70",
            "70-80",
            "80-90",
            "90-100"
    );

    private ScoreHistogramBucket() {}

    public static List<String> allBuckets() {
        return ALL_BUCKETS;
    }

    public static String bucketFor(BigDecimal score) {
        Objects.requireNonNull(score, "score must not be null");
        BigDecimal normalized = score.setScale(2, RoundingMode.HALF_UP);
        if (normalized.compareTo(ZERO) < 0 || normalized.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("score must be between 0.00 and 100.00, got: " + score);
        }
        int index = normalized.intValue() / 10;
        if (index >= ALL_BUCKETS.size()) {
            index = ALL_BUCKETS.size() - 1;
        }
        return ALL_BUCKETS.get(index);
    }
}
