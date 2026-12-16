package com.smarthiring.scoring;

import com.smarthiring.applications.EducationLevel;

public final class EducationScorer {
    private EducationScorer() {
    }

    public static double score(EducationLevel candidateEducation, EducationLevel minEducationRequired) {
        EducationLevel candidate = candidateEducation == null ? EducationLevel.NONE : candidateEducation;
        EducationLevel required = minEducationRequired == null ? EducationLevel.NONE : minEducationRequired;
        if (required.level() == 0) {
            return 1.0;
        }
        return Math.min(1.0, (double) candidate.level() / (double) required.level());
    }

    public static double score(String candidateEducation, String minEducationRequired) {
        EducationLevel candidate = EducationLevel.parse(candidateEducation).orElse(EducationLevel.NONE);
        EducationLevel required = EducationLevel.parse(minEducationRequired).orElse(EducationLevel.NONE);
        return score(candidate, required);
    }
}
