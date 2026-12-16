package com.smarthiring.scoring;

import com.fasterxml.jackson.annotation.JsonProperty;

public record ForceRescoreResponse(
        String status,
        @JsonProperty("job_id") long jobId,
        int version
) {
    public static ForceRescoreResponse accepted(long jobId, int version) {
        return new ForceRescoreResponse("accepted", jobId, version);
    }
}
