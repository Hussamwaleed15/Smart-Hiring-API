package com.smarthiring.messaging;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/** Value of the {@code rescore} topic, schema version 1: {@code {"job_id": 2001, "version": 2}}. */
public record RescoreMessage(@JsonProperty("job_id") Long jobId, @JsonProperty("version") Long version) {
    public RescoreMessage {
        Objects.requireNonNull(jobId, "job_id is required");
        Objects.requireNonNull(version, "version is required");
    }
}
