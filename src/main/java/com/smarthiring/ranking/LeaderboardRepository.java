package com.smarthiring.ranking;

import java.util.List;
import java.util.Optional;

/**
 * Contract for the Redis-backed leaderboard hot path (Route 12)
 * and its durable recovery operations.
 */
public interface LeaderboardRepository {

    /**
     * Stores or updates a scored application in Redis.
     * Updates {@code job:{id}:rank} (or {@code job:{id}:knocked_out}),
     * candidate hash {@code app:{id}}, and job counters.
     */
    void recordScoredApplication(RankedApplicationRecord record);

    /**
     * Executes Route 12 query against Redis with exact tie-breaking,
     * pagination, optional filtering, and blind-review projection.
     */
    LeaderboardResponse queryLeaderboard(LeaderboardQuery query);

    /**
     * Returns the 1-based live rank of an application for Route 9,
     * or empty if the application is not ranked / knocked out.
     */
    Optional<Integer> getLiveRank(long jobId, String applicationId);

    /**
     * Populates job metadata in {@code job:{id}} and registers the job in {@code jobs:ids}.
     */
    void saveJobMetadata(JobProjectionMetadata metadata);

    /**
     * Atomically clears and rebuilds the Redis leaderboard projection
     * for a job from durable records.
     */
    void rebuildLeaderboard(JobProjectionMetadata metadata, List<RankedApplicationRecord> records);

    /**
     * Removes all Redis leaderboard keys for a job (used during Route 17 delete).
     */
    void deleteJobLeaderboard(long jobId);

    /**
     * Returns true if the job exists in Redis.
     */
    boolean jobExists(long jobId);
}
