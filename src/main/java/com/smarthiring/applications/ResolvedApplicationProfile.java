package com.smarthiring.applications;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Validated, normalized application profile after applying structured-data precedence rules.
 */
public record ResolvedApplicationProfile(
        String applicationId,
        String candidateName,
        String normalizedEmail,
        String phone,
        String location,
        String cvText,
        List<String> effectiveSkills,
        BigDecimal effectiveYearsExperience,
        EducationLevel effectiveEducation,
        Instant submittedAt
) {
}
