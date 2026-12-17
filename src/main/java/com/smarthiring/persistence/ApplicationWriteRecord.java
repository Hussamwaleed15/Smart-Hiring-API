package com.smarthiring.persistence;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

public record ApplicationWriteRecord(
        String applicationId,
        long jobId,
        String name,
        String email,
        String phone,
        String location,
        String cvText,
        String cvSha256,
        List<String> skills,
        BigDecimal yearsExperience,
        String education,
        String processingStatus,
        BigDecimal score,
        String breakdownJson,
        List<String> matchedSkills,
        List<String> missingSkills,
        boolean knockedOut,
        int jobVersion,
        Integer scoredVersion,
        OffsetDateTime appliedAt,
        OffsetDateTime scoredAt
) {
    public ApplicationWriteRecord {
        if (applicationId == null || applicationId.isBlank()) {
            throw new IllegalArgumentException("applicationId must not be blank");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email must not be blank");
        }
        if (cvText == null || cvText.isEmpty()) {
            throw new IllegalArgumentException("cvText must not be empty");
        }
        email = email.trim().toLowerCase(Locale.ROOT);
        cvSha256 = (cvSha256 == null || cvSha256.isBlank()) ? CvHash.sha256Hex(cvText) : cvSha256;
        skills = skills == null ? List.of() : List.copyOf(skills);
        yearsExperience = yearsExperience == null ? BigDecimal.ZERO : yearsExperience;
        education = (education == null || education.isBlank()) ? "NONE" : education;
        processingStatus = (processingStatus == null || processingStatus.isBlank()) ? "QUEUED" : processingStatus;
        matchedSkills = matchedSkills == null ? null : List.copyOf(matchedSkills);
        missingSkills = missingSkills == null ? null : List.copyOf(missingSkills);
    }

    /** An accepted application that could not be scored; it is never ranked. */
    public static ApplicationWriteRecord failed(
            String applicationId,
            long jobId,
            String name,
            String email,
            String phone,
            String location,
            int jobVersion,
            OffsetDateTime appliedAt
    ) {
        return new ApplicationWriteRecord(applicationId, jobId, name, email, phone, location,
                FailedApplicationRecorder.UNREADABLE_CV_PLACEHOLDER, null, List.of(), BigDecimal.ZERO, "NONE",
                "FAILED", null, null, null, null, false, jobVersion, null, appliedAt, null);
    }

    public static ApplicationWriteRecord queued(
            String applicationId,
            long jobId,
            String name,
            String email,
            String phone,
            String location,
            String cvText,
            List<String> skills,
            BigDecimal yearsExperience,
            String education,
            int jobVersion,
            OffsetDateTime appliedAt
    ) {
        return new ApplicationWriteRecord(
                applicationId,
                jobId,
                name,
                email,
                phone,
                location,
                cvText,
                CvHash.sha256Hex(cvText),
                skills,
                yearsExperience,
                education,
                "QUEUED",
                null,
                null,
                null,
                null,
                false,
                jobVersion,
                null,
                appliedAt,
                null
        );
    }

    public static ApplicationWriteRecord scored(
            String applicationId,
            long jobId,
            String name,
            String email,
            String phone,
            String location,
            String cvText,
            List<String> skills,
            BigDecimal yearsExperience,
            String education,
            BigDecimal score,
            String breakdownJson,
            List<String> matchedSkills,
            List<String> missingSkills,
            boolean knockedOut,
            int jobVersion,
            int scoredVersion,
            OffsetDateTime appliedAt,
            OffsetDateTime scoredAt
    ) {
        return new ApplicationWriteRecord(
                applicationId,
                jobId,
                name,
                email,
                phone,
                location,
                cvText,
                CvHash.sha256Hex(cvText),
                skills,
                yearsExperience,
                education,
                "SCORED",
                score,
                breakdownJson,
                matchedSkills,
                missingSkills,
                knockedOut,
                jobVersion,
                scoredVersion,
                appliedAt,
                scoredAt
        );
    }

    int effectiveVersion() {
        return scoredVersion == null ? 0 : scoredVersion;
    }
}
