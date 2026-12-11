package com.smarthiring.ranking;

/**
 * Job-level leaderboard metadata stored in Redis hash {@code job:{id}} and rebuilt from PostgreSQL.
 */
public record JobProjectionMetadata(
        long jobId,
        int version,
        long changeSeq,
        boolean blindReview,
        long totalReceived,
        long totalScored,
        long totalKnockedOut
) {
    public JobProjectionMetadata {
        if (jobId <= 0) {
            throw new IllegalArgumentException("jobId must be positive");
        }
        if (version < 1) {
            throw new IllegalArgumentException("version must be >= 1");
        }
        if (changeSeq < 0 || totalReceived < 0 || totalScored < 0 || totalKnockedOut < 0) {
            throw new IllegalArgumentException("counters and changeSeq must be >= 0");
        }
    }
}
