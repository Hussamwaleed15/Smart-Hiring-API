package com.smarthiring.ranking;

/**
 * Canonical Redis key builders aligned with {@code docs/API_CONTRACT.md}.
 */
public final class LeaderboardKeys {

    public static final String JOBS_IDS_SET = "jobs:ids";

    private LeaderboardKeys() {}

    public static String jobHash(long jobId) {
        return "job:" + jobId;
    }

    public static String jobRankZSet(long jobId) {
        return "job:" + jobId + ":rank";
    }

    public static String jobExactRankZSet(long jobId) {
        return "job:" + jobId + ":rank:exact";
    }

    public static String jobKnockedOutZSet(long jobId) {
        return "job:" + jobId + ":knocked_out";
    }

    public static String jobExactKnockedOutZSet(long jobId) {
        return "job:" + jobId + ":ko:exact";
    }

    public static String applicationHash(String applicationId) {
        return "app:" + applicationId;
    }
}
