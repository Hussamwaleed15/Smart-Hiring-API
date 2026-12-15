package com.smarthiring.ranking;

import java.util.Locale;
import java.util.Optional;

/**
 * Recruiter decision states defined by the API contract.
 */
public enum Decision {
    NEW,
    SHORTLISTED,
    REJECTED,
    HIRED;

    public static Optional<Decision> fromFilterParam(String raw) {
        if (raw == null || raw.isBlank() || "all".equalsIgnoreCase(raw.trim())) {
            return Optional.empty();
        }
        try {
            return Optional.of(Decision.valueOf(raw.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            throw new InvalidLeaderboardQueryException("Unsupported decision filter: " + raw);
        }
    }

    public static Decision fromStoredValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return NEW;
        }
        return Decision.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    }
}
