package com.smarthiring.jobs;

import com.fasterxml.jackson.annotation.JsonProperty;

public record DeleteJobResponse(
        String status,
        @JsonProperty("job_id") long jobId,
        @JsonProperty("applications_deleted") long applicationsDeleted
) {
}
