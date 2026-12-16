package com.smarthiring.applications;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record ApplicationSearchResponse(
        @JsonProperty("job_id") long jobId,
        long total,
        int limit,
        int offset,
        List<ApplicationViewResponse> applications
) {
    public ApplicationSearchResponse {
        applications = applications == null ? List.of() : List.copyOf(applications);
    }
}
