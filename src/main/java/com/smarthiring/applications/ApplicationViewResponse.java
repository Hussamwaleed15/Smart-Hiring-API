package com.smarthiring.applications;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Contract response DTO for Route 9 (GET /api/v1/applications/{application_id}).
 * Nullable scoring fields serialize explicitly as JSON null while QUEUED or FAILED.
 */
public record ApplicationViewResponse(
        @JsonProperty("application_id") String applicationId,
        @JsonProperty("job_id") long jobId,
        CandidateDto candidate,
        List<String> skills,
        @JsonProperty("years_experience") BigDecimal yearsExperience,
        EducationLevel education,
        @JsonProperty("processing_status") ProcessingStatus processingStatus,
        BigDecimal score,
        Integer rank,
        ScoreBreakdownDto breakdown,
        @JsonProperty("matched_skills") List<String> matchedSkills,
        @JsonProperty("missing_skills") List<String> missingSkills,
        @JsonProperty("knocked_out") boolean knockedOut,
        ApplicationDecision decision,
        @JsonProperty("job_version") int jobVersion,
        @JsonProperty("scored_version") Integer scoredVersion,
        @JsonProperty("applied_at") Instant appliedAt,
        @JsonProperty("scored_at") Instant scoredAt
) {
}
