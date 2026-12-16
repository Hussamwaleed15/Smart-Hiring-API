package com.smarthiring.scoring;

import com.smarthiring.applications.EducationLevel;

import java.util.List;
import java.util.Objects;

public record JobScoringProfile(
        long jobId,
        int version,
        String description,
        List<RequiredSkill> requiredSkills,
        List<String> niceToHaveSkills,
        double minYearsExperience,
        EducationLevel minEducation,
        ScoringWeights weights
) {
    public JobScoringProfile {
        if (jobId <= 0) {
            throw new IllegalArgumentException("jobId must be positive");
        }
        if (version < 1) {
            throw new IllegalArgumentException("version must be >= 1");
        }
        description = description == null ? "" : description;
        requiredSkills = requiredSkills == null ? List.of() : List.copyOf(requiredSkills);
        niceToHaveSkills = niceToHaveSkills == null ? List.of() : List.copyOf(niceToHaveSkills);
        minYearsExperience = Math.max(0.0, minYearsExperience);
        minEducation = minEducation == null ? EducationLevel.NONE : minEducation;
        weights = Objects.requireNonNullElse(weights, ScoringWeights.DEFAULT);
    }
}
