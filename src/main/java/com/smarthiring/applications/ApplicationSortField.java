package com.smarthiring.applications;

import java.util.Locale;

public enum ApplicationSortField {
    SCORE,
    APPLIED_AT,
    NAME;

    public static ApplicationSortField fromQueryParam(String raw) {
        if (raw == null || raw.isBlank()) {
            return SCORE;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "score" -> SCORE;
            case "applied_at" -> APPLIED_AT;
            case "name" -> NAME;
            default -> throw new ApplicationContractException(
                    ApplicationErrorCode.VALIDATION_ERROR,
                    "sort must be one of: score, applied_at, name"
            );
        };
    }
}
