package com.smarthiring.system;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SystemStatsResponse(
        @JsonProperty("applications_received") long applicationsReceived,
        @JsonProperty("applications_scored") long applicationsScored,
        @JsonProperty("applications_duplicate") long applicationsDuplicate,
        @JsonProperty("applications_rejected") long applicationsRejected,
        @JsonProperty("applications_failed") long applicationsFailed,
        @JsonProperty("queue_lag") long queueLag,
        @JsonProperty("applications_per_sec") double applicationsPerSec,
        @JsonProperty("scored_per_sec") double scoredPerSec,
        @JsonProperty("requests") long requests,
        @JsonProperty("jobs") long jobs,
        @JsonProperty("sse_clients") long sseClients,
        @JsonProperty("uptime_sec") double uptimeSec
) {
}
