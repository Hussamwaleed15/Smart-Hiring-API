package com.smarthiring.scoring;

/**
 * A required skill specification for a job.
 */
public record RequiredSkill(String name, int weight, boolean mustHave) {

    public RequiredSkill {
        String normalized = SkillNormalizer.normalize(name);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Required skill name must not be blank");
        }
        if (weight < 1 || weight > 5) {
            throw new IllegalArgumentException("Required skill weight must be between 1 and 5");
        }
        name = normalized;
    }
}
