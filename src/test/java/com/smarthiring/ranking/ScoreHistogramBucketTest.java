package com.smarthiring.ranking;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScoreHistogramBucketTest {

    @Test
    void mapsAllBoundaryScoresToCanonicalBuckets() {
        assertEquals("0-10", ScoreHistogramBucket.bucketFor(new BigDecimal("0.00")));
        assertEquals("0-10", ScoreHistogramBucket.bucketFor(new BigDecimal("9.99")));
        assertEquals("10-20", ScoreHistogramBucket.bucketFor(new BigDecimal("10.00")));
        assertEquals("40-50", ScoreHistogramBucket.bucketFor(new BigDecimal("49.99")));
        assertEquals("50-60", ScoreHistogramBucket.bucketFor(new BigDecimal("50.00")));
        assertEquals("80-90", ScoreHistogramBucket.bucketFor(new BigDecimal("89.99")));
        assertEquals("90-100", ScoreHistogramBucket.bucketFor(new BigDecimal("90.00")));
        assertEquals("90-100", ScoreHistogramBucket.bucketFor(new BigDecimal("100.00")));
    }

    @Test
    void returnsTenCanonicalBucketsInOrder() {
        assertEquals(
                List.of("0-10", "10-20", "20-30", "30-40", "40-50", "50-60", "60-70", "70-80", "80-90", "90-100"),
                ScoreHistogramBucket.allBuckets()
        );
    }

    @Test
    void rejectsOutOfRangeScores() {
        assertThrows(IllegalArgumentException.class, () -> ScoreHistogramBucket.bucketFor(new BigDecimal("-0.01")));
        assertThrows(IllegalArgumentException.class, () -> ScoreHistogramBucket.bucketFor(new BigDecimal("100.01")));
        assertThrows(NullPointerException.class, () -> ScoreHistogramBucket.bucketFor(null));
    }
}
