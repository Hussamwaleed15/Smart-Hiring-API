package com.smarthiring.applications;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Contract 202 Accepted response DTO for Routes 6 and 7.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApplicationAcceptedResponse(
        String status,
        @JsonProperty("application_id") String applicationId,
        Boolean duplicate
) {
    public static final String ACCEPTED_STATUS = "accepted";

    public static ApplicationAcceptedResponse accepted(String applicationId) {
        return new ApplicationAcceptedResponse(ACCEPTED_STATUS, applicationId, null);
    }

    public static ApplicationAcceptedResponse duplicate(String applicationId) {
        return new ApplicationAcceptedResponse(ACCEPTED_STATUS, applicationId, Boolean.TRUE);
    }
}
