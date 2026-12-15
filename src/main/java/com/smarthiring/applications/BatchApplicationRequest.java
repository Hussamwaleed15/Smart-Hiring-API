package com.smarthiring.applications;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Contract request body for Route 8 (POST /api/v1/jobs/{job_id}/applications/batch).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BatchApplicationRequest(
        List<ApplicationSubmissionRequest> applications
) {
}
