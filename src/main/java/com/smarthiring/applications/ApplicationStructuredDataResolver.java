package com.smarthiring.applications;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Enforces the contract structured-data precedence rule:
 * explicit structured fields (skills, years_experience, education) always take precedence
 * over values extracted from cv_text.
 */
public final class ApplicationStructuredDataResolver {
    private ApplicationStructuredDataResolver() {
    }

    public static ResolvedApplicationProfile resolve(
            ApplicationSubmissionRequest request,
            ExtractedCvData extractedCvData,
            Instant fallbackSubmittedAt
    ) {
        ApplicationContractValidator.validateSingleSubmission(request);
        ExtractedCvData fallback = extractedCvData == null ? ExtractedCvData.EMPTY : extractedCvData;

        List<String> effectiveSkills;
        if (request.skills() != null) {
            effectiveSkills = List.copyOf(request.skills());
        } else if (fallback.skills() != null) {
            effectiveSkills = List.copyOf(fallback.skills());
        } else {
            effectiveSkills = List.of();
        }

        BigDecimal effectiveYears;
        if (request.yearsExperience() != null) {
            effectiveYears = request.yearsExperience();
        } else if (fallback.yearsExperience() != null) {
            effectiveYears = fallback.yearsExperience();
        } else {
            effectiveYears = BigDecimal.ZERO;
        }

        EducationLevel effectiveEducation;
        if (request.education() != null) {
            effectiveEducation = EducationLevel.parse(request.education()).orElseThrow();
        } else if (fallback.education() != null) {
            effectiveEducation = fallback.education();
        } else {
            effectiveEducation = EducationLevel.NONE;
        }

        Instant submittedAt = request.submittedAt() != null
                ? ApplicationTimestampParser.parseUtc(request.submittedAt())
                : fallbackSubmittedAt;

        return new ResolvedApplicationProfile(
                request.applicationId(),
                request.candidate().name().trim(),
                ApplicationContractValidator.normalizeEmail(request.candidate().email()),
                request.candidate().phone(),
                request.candidate().location(),
                request.cvText(),
                effectiveSkills,
                effectiveYears,
                effectiveEducation,
                submittedAt
        );
    }
}
