package com.smarthiring.scoring;

import com.smarthiring.applications.EducationLevel;

import java.util.List;
import java.util.Objects;

public record ScoringCandidateInput(
        String applicationId,
        List<String> skills,
        double yearsExperience,
        EducationLevel education,
        String cvText
) {
    public ScoringCandidateInput {
        Objects.requireNonNull(applicationId, "applicationId must not be null");
        if (applicationId.isBlank()) {
            throw new IllegalArgumentException("applicationId must not be blank");
        }
        skills = skills == null ? List.of() : List.copyOf(skills);
        education = education == null ? EducationLevel.NONE : education;
        cvText = cvText == null ? "" : cvText;
    }
}
