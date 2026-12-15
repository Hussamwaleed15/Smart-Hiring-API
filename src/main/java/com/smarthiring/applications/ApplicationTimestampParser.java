package com.smarthiring.applications;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * Parses contract ISO-8601 timestamps in UTC.
 * Per API_CONTRACT.md, a missing timezone suffix is treated as UTC.
 */
public final class ApplicationTimestampParser {
    private ApplicationTimestampParser() {
    }

    public static Instant parseUtc(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.INVALID_APPLICATION,
                    "timestamp must not be blank"
            );
        }
        String trimmed = raw.trim();
        try {
            return OffsetDateTime.parse(trimmed).toInstant();
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException exception) {
                throw new ApplicationContractException(
                        ApplicationErrorCode.INVALID_APPLICATION,
                        "submitted_at must be a valid ISO-8601 timestamp",
                        exception
                );
            }
        }
    }
}
