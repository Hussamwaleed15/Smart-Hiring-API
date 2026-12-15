package com.smarthiring.ranking;

/**
 * Raised when a requested job does not exist in the leaderboard store or system of record.
 */
public class JobNotFoundException extends RuntimeException {

    private final long jobId;

    public JobNotFoundException(long jobId) {
        super("job not found: " + jobId);
        this.jobId = jobId;
    }

    public long getJobId() {
        return jobId;
    }

    public String getErrorCode() {
        return "JOB_NOT_FOUND";
    }
}
