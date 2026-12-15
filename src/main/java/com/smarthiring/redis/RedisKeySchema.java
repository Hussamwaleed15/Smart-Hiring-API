package com.smarthiring.redis;

import java.time.Duration;

/**
 * Canonical Redis key and Pub/Sub channel naming matching {@code docs/API_CONTRACT.md}.
 *
 * <p>Supports an optional key prefix for test isolation or future namespace scoping while
 * keeping the default prefix empty so production keys match the public contract verbatim.
 */
public final class RedisKeySchema {
    /** Contract TTL for closed job keys: 7 days after CLOSED. */
    public static final Duration CLOSED_JOB_TTL = Duration.ofDays(7);

    public static final RedisKeySchema DEFAULT = new RedisKeySchema("");

    private final String prefix;

    public RedisKeySchema(String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            this.prefix = "";
        } else {
            String trimmed = prefix.trim();
            if (trimmed.isEmpty() || containsWhitespace(trimmed)) {
                throw new IllegalArgumentException("Key prefix must not contain whitespace");
            }
            this.prefix = trimmed.endsWith(":") ? trimmed : trimmed + ":";
        }
    }

    public String prefix() {
        return prefix;
    }

    public String job(long jobId) {
        return prefix + "job:" + requirePositiveJobId(jobId);
    }

    public String jobRank(long jobId) {
        return job(jobId) + ":rank";
    }

    public String jobEmails(long jobId) {
        return job(jobId) + ":emails";
    }

    public String jobChanges(long jobId) {
        return job(jobId) + ":changes";
    }

    public String jobHistogram(long jobId) {
        return job(jobId) + ":hist";
    }

    public String jobSkills(long jobId) {
        return job(jobId) + ":skills";
    }

    public String jobTop(long jobId) {
        return job(jobId) + ":top";
    }

    public String jobPubChannel(long jobId) {
        return job(jobId) + ":pub";
    }

    public String application(String applicationId) {
        return prefix + "app:" + requireValidId(applicationId, "applicationId");
    }

    public String jobsIds() {
        return prefix + "jobs:ids";
    }

    public String jobsOpen() {
        return prefix + "jobs:open";
    }

    private static long requirePositiveJobId(long jobId) {
        if (jobId <= 0) {
            throw new IllegalArgumentException("jobId must be positive, got: " + jobId);
        }
        return jobId;
    }

    private static String requireValidId(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        if (containsWhitespace(value) || value.indexOf(':') >= 0) {
            throw new IllegalArgumentException(field + " must not contain whitespace or ':'");
        }
        return value;
    }

    private static boolean containsWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                return true;
            }
        }
        return false;
    }
}
