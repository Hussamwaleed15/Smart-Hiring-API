package com.smarthiring.ranking;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Validated query parameters for Route 12 ({@code GET /api/v1/jobs/{job_id}/leaderboard}).
 */
public record LeaderboardQuery(
        long jobId,
        int limit,
        int offset,
        BigDecimal minScore,
        Optional<Decision> decision,
        Set<String> requiredSkills,
        boolean includeKnockedOut,
        boolean includeBreakdown
) {
    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 500;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public LeaderboardQuery {
        if (jobId <= 0) {
            throw new InvalidLeaderboardQueryException("jobId must be positive");
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new InvalidLeaderboardQueryException("limit must be between 1 and " + MAX_LIMIT);
        }
        if (offset < 0) {
            throw new InvalidLeaderboardQueryException("offset must be >= 0");
        }
        if (minScore == null) {
            minScore = BigDecimal.ZERO;
        }
        if (minScore.compareTo(BigDecimal.ZERO) < 0 || minScore.compareTo(HUNDRED) > 0) {
            throw new InvalidLeaderboardQueryException("min_score must be between 0 and 100");
        }
        decision = decision == null ? Optional.empty() : decision;
        requiredSkills = SkillAliasNormalizer.normalizeAll(requiredSkills);
    }

    public static LeaderboardQuery defaults(long jobId) {
        return new LeaderboardQuery(
                jobId,
                DEFAULT_LIMIT,
                0,
                BigDecimal.ZERO,
                Optional.empty(),
                Set.of(),
                false,
                false
        );
    }

    public boolean isHotPathUnfiltered() {
        return minScore.compareTo(BigDecimal.ZERO) == 0
                && decision.isEmpty()
                && requiredSkills.isEmpty()
                && !includeKnockedOut;
    }

    public static Builder builder(long jobId) {
        return new Builder(jobId);
    }

    public static final class Builder {
        private final long jobId;
        private int limit = DEFAULT_LIMIT;
        private int offset = 0;
        private BigDecimal minScore = BigDecimal.ZERO;
        private Optional<Decision> decision = Optional.empty();
        private List<String> skills = List.of();
        private boolean includeKnockedOut = false;
        private boolean includeBreakdown = false;

        private Builder(long jobId) {
            this.jobId = jobId;
        }

        public Builder limit(int limit) {
            this.limit = limit;
            return this;
        }

        public Builder offset(int offset) {
            this.offset = offset;
            return this;
        }

        public Builder minScore(BigDecimal minScore) {
            this.minScore = minScore;
            return this;
        }

        public Builder minScore(double minScore) {
            this.minScore = BigDecimal.valueOf(minScore);
            return this;
        }

        public Builder decision(Decision decision) {
            this.decision = Optional.ofNullable(decision);
            return this;
        }

        public Builder decisionParam(String rawDecision) {
            this.decision = Decision.fromFilterParam(rawDecision);
            return this;
        }

        public Builder skills(List<String> skills) {
            this.skills = skills == null ? List.of() : List.copyOf(skills);
            return this;
        }

        public Builder includeKnockedOut(boolean includeKnockedOut) {
            this.includeKnockedOut = includeKnockedOut;
            return this;
        }

        public Builder includeBreakdown(boolean includeBreakdown) {
            this.includeBreakdown = includeBreakdown;
            return this;
        }

        public LeaderboardQuery build() {
            return new LeaderboardQuery(
                    jobId,
                    limit,
                    offset,
                    minScore,
                    decision,
                    Set.copyOf(skills),
                    includeKnockedOut,
                    includeBreakdown
            );
        }
    }
}
