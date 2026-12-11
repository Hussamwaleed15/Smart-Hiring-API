package com.smarthiring.ranking;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;

/**
 * Route 12 ({@code GET /api/v1/jobs/{job_id}/leaderboard}) response model.
 */
public record LeaderboardResponse(
        @JsonProperty("job_id") long jobId,
        @JsonProperty("job_version") int jobVersion,
        @JsonProperty("change_seq") long changeSeq,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("total_received") long totalReceived,
        @JsonProperty("total_scored") long totalScored,
        @JsonProperty("total_ranked") long totalRanked,
        int limit,
        int offset,
        List<LeaderboardEntry> entries
) {}
