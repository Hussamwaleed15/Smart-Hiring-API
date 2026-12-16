package com.smarthiring.applications;

import com.fasterxml.jackson.annotation.JsonProperty;

public record UpdateDecisionResponse(
        String status,
        @JsonProperty("application_id") String applicationId,
        ApplicationDecision decision
) {
    public static UpdateDecisionResponse updated(String applicationId, ApplicationDecision decision) {
        return new UpdateDecisionResponse("updated", applicationId, decision);
    }
}
