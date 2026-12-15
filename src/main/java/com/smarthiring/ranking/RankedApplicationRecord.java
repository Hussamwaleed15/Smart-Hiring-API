package com.smarthiring.ranking;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Scored application state indexed in the Redis leaderboard and reconstructed from PostgreSQL.
 */
public record RankedApplicationRecord(
        String applicationId,
        long jobId,
        String candidateName,
        BigDecimal score,
        Instant appliedAt,
        Decision decision,
        int scoredVersion,
        boolean knockedOut,
        Set<String> skills,
        ScoreBreakdown breakdown,
        List<String> matchedSkills,
        List<String> missingSkills
) {
    public RankedApplicationRecord {
        if (applicationId == null || applicationId.isBlank()) {
            throw new IllegalArgumentException("applicationId must not be blank");
        }
        if (jobId <= 0) {
            throw new IllegalArgumentException("jobId must be positive");
        }
        Objects.requireNonNull(candidateName, "candidateName must not be null");
        Objects.requireNonNull(score, "score must not be null");
        score = score.setScale(2, RoundingMode.HALF_UP);
        if (score.compareTo(BigDecimal.ZERO) < 0 || score.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("score must be between 0.00 and 100.00");
        }
        Objects.requireNonNull(appliedAt, "appliedAt must not be null");
        decision = decision == null ? Decision.NEW : decision;
        if (scoredVersion < 1) {
            throw new IllegalArgumentException("scoredVersion must be >= 1");
        }
        skills = SkillAliasNormalizer.normalizeAll(skills);
        matchedSkills = matchedSkills == null ? List.of() : List.copyOf(matchedSkills);
        missingSkills = missingSkills == null ? List.of() : List.copyOf(missingSkills);
    }
}
