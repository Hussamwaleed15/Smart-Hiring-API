package com.smarthiring.jobs;

import com.fasterxml.jackson.annotation.JsonProperty;

public record UpdateJobResponse(
        String status,
        @JsonProperty("job_id") long jobId,
        int version,
        boolean rescoring
) {
}
