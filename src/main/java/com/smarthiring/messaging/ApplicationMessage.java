package com.smarthiring.messaging;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Value of the {@code applications} topic, schema version 1: the Application of the API contract
 * plus {@code job_id} and {@code received_at}. Optional fields are null when absent.
 * A null {@code skills} (not declared, extract from the CV) differs from an empty list (declared none).
 */
public record ApplicationMessage(
        @JsonProperty("application_id") String applicationId,
        @JsonProperty("job_id") Long jobId,
        @JsonProperty("candidate") Candidate candidate,
        @JsonProperty("cv_text") String cvText,
        @JsonProperty("skills") List<String> skills,
        @JsonProperty("years_experience") Double yearsExperience,
        @JsonProperty("education") String education,
        @JsonProperty("submitted_at") Instant submittedAt,
        @JsonProperty("received_at") Instant receivedAt) {

    public ApplicationMessage {
        Objects.requireNonNull(applicationId, "application_id is required");
        if (applicationId.isBlank()) {
            throw new IllegalArgumentException("application_id must not be blank");
        }
        Objects.requireNonNull(jobId, "job_id is required");
        Objects.requireNonNull(candidate, "candidate is required");
        Objects.requireNonNull(cvText, "cv_text is required");
        Objects.requireNonNull(receivedAt, "received_at is required");
        skills = skills == null ? null : List.copyOf(skills);
    }
}
