package com.smarthiring.scoring;

public record ScoringWeights(
        double skills,
        double experience,
        double education,
        double textSimilarity
) {
    public static final ScoringWeights DEFAULT = new ScoringWeights(0.50, 0.20, 0.10, 0.20);
    private static final double SUM_TOLERANCE = 0.001;

    public ScoringWeights {
        validateComponent(skills, "skills");
        validateComponent(experience, "experience");
        validateComponent(education, "education");
        validateComponent(textSimilarity, "textSimilarity");
        double sum = skills + experience + education + textSimilarity;
        if (Math.abs(sum - 1.0) > SUM_TOLERANCE) {
            throw new IllegalArgumentException("Scoring weights must sum to 1.0 within 0.001, got: " + sum);
        }
    }

    private static void validateComponent(double value, String name) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException("Weight '" + name + "' must be between 0.0 and 1.0");
        }
    }
}
