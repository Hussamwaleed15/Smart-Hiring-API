package com.smarthiring.applications;

import java.util.List;

/**
 * Contract 202 Accepted response DTO for Route 8 (batch application ingestion).
 * Enforces the contract cap of at most 10 reported per-item errors.
 */
public record BatchApplicationResponse(
        String status,
        int accepted,
        int duplicates,
        int rejected,
        List<BatchItemError> errors
) {
    public static final String ACCEPTED_STATUS = "accepted";

    public BatchApplicationResponse {
        errors = errors == null
                ? List.of()
                : List.copyOf(errors.subList(0, Math.min(errors.size(), ApplicationLimits.BATCH_MAX_REPORTED_ERRORS)));
    }

    public static BatchApplicationResponse accepted(
            int accepted,
            int duplicates,
            int rejected,
            List<BatchItemError> errors
    ) {
        return new BatchApplicationResponse(ACCEPTED_STATUS, accepted, duplicates, rejected, errors);
    }
}
