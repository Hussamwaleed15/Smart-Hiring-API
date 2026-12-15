package com.smarthiring.applications;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.List;

/**
 * Contract input DTO for Route 6 (single application) and Route 8 (batch item).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApplicationSubmissionRequest(
        @JsonProperty("application_id") String applicationId,
        CandidateDto candidate,
        @JsonProperty("cv_text") String cvText,
        List<String> skills,
        @JsonProperty("years_experience") BigDecimal yearsExperience,
        String education,
        @JsonProperty("submitted_at") String submittedAt
) {
}
