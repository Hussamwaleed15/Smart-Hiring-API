package com.smarthiring.jobs;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CloseJobResponse(
        String status,
        @JsonProperty("job_id") long jobId
) {
}
