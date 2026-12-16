package com.smarthiring.scoring;

public final class ExperienceScorer {
    private ExperienceScorer() {
    }

    public static double score(double candidateYears, double minYearsRequired) {
        if (Double.isNaN(candidateYears) || Double.isInfinite(candidateYears)) {
            throw new IllegalArgumentException("candidateYears must be finite");
        }
        if (Double.isNaN(minYearsRequired) || Double.isInfinite(minYearsRequired)) {
            throw new IllegalArgumentException("minYearsRequired must be finite");
        }
        if (minYearsRequired <= 0.0) {
            return 1.0;
        }
        if (candidateYears <= 0.0) {
            return 0.0;
        }
        return Math.min(1.0, candidateYears / minYearsRequired);
    }
}
