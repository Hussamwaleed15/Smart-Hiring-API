package com.smarthiring.ranking;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record JobStatsResponse(
        @JsonProperty("job_id") long jobId,
        FunnelStats funnel,
        @JsonProperty("score_histogram") Map<String, Long> scoreHistogram,
        ScorePercentiles score,
        @JsonProperty("skill_coverage") List<SkillCoverageItem> skillCoverage,
        @JsonProperty("most_missing_required") List<MissingSkillItem> mostMissingRequired,
        @JsonProperty("applications_per_minute") double applicationsPerMinute,
        @JsonProperty("scored_per_sec") double scoredPerSec
) {
    public JobStatsResponse {
        scoreHistogram = scoreHistogram == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(scoreHistogram));
        skillCoverage = skillCoverage == null ? List.of() : List.copyOf(skillCoverage);
        mostMissingRequired = mostMissingRequired == null ? List.of() : List.copyOf(mostMissingRequired);
    }

    public record FunnelStats(
            long received,
            long queued,
            long scored,
            long failed,
            @JsonProperty("knocked_out") long knockedOut,
            long shortlisted,
            long rejected,
            long hired
    ) {
    }

    public record ScorePercentiles(
            double avg,
            double p50,
            double p90,
            double max
    ) {
    }

    public record SkillCoverageItem(
            String skill,
            long candidates,
            double fraction
    ) {
    }

    public record MissingSkillItem(
            String skill,
            long missing
    ) {
    }
}
