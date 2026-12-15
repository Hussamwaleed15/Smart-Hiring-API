package com.smarthiring.ranking;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Single leaderboard entry matching Route 12 response contract.
 */
public record LeaderboardEntry(
        Integer rank,
        @JsonProperty("application_id") String applicationId,
        String name,
        double score,
        Decision decision,
        @JsonProperty("scored_version") int scoredVersion,
        @JsonInclude(JsonInclude.Include.NON_NULL) ScoreBreakdown breakdown,
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("matched_skills") List<String> matchedSkills,
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("missing_skills") List<String> missingSkills
) {}
