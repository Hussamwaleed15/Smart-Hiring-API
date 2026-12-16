package com.smarthiring.applications;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateDecisionRequest(
        String decision,
        String note
) {
}
