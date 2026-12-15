package com.smarthiring.scoring;

import java.util.List;

/**
 * Deterministic output of weighted skill matching and must-have evidence evaluation.
 */
public record SkillMatchResult(
        double requiredFraction,
        double niceFraction,
        double score,
        List<String> matchedSkills,
        List<String> missingSkills,
        List<String> missingMustHaveSkills
) {

    public SkillMatchResult {
        matchedSkills = List.copyOf(matchedSkills);
        missingSkills = List.copyOf(missingSkills);
        missingMustHaveSkills = List.copyOf(missingMustHaveSkills);
    }

    public boolean hasMissingMustHave() {
        return !missingMustHaveSkills.isEmpty();
    }
}
