package com.smarthiring.scoring;

import java.util.List;

public record ScoringOutcome(
        String applicationId,
        long jobId,
        int scoredVersion,
        double score,
        double skillsScore,
        double experienceScore,
        double educationScore,
        double textSimilarityScore,
        List<String> matchedSkills,
        List<String> missingSkills,
        boolean knockedOut
) {
    public ScoringOutcome {
        matchedSkills = matchedSkills == null ? List.of() : List.copyOf(matchedSkills);
        missingSkills = missingSkills == null ? List.of() : List.copyOf(missingSkills);
    }
}
