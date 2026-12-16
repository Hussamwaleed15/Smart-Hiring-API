package com.smarthiring.scoring;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public class CandidateScoringEngine {
    private final TfIdfCosineSimilarity textSimilarity;

    public CandidateScoringEngine() {
        this(new TfIdfCosineSimilarity());
    }

    public CandidateScoringEngine(TfIdfCosineSimilarity textSimilarity) {
        this.textSimilarity = Objects.requireNonNull(textSimilarity, "textSimilarity must not be null");
    }

    public ScoringOutcome score(JobScoringProfile job, ScoringCandidateInput candidate) {
        Objects.requireNonNull(job, "job must not be null");
        Objects.requireNonNull(candidate, "candidate must not be null");

        String jobDocument = TfIdfCosineSimilarity.buildJobDocument(
                job.description(),
                job.requiredSkills(),
                job.niceToHaveSkills()
        );
        double similarity = job.weights().textSimilarity() == 0.0
                ? 0.0
                : textSimilarity.score(jobDocument, candidate.cvText());
        return scoreWithTextSimilarity(job, candidate, similarity);
    }

    ScoringOutcome scoreWithTextSimilarity(
            JobScoringProfile job,
            ScoringCandidateInput candidate,
            double resolvedTextSimilarity
    ) {
        double clampedSimilarity = Math.max(0.0, Math.min(1.0, resolvedTextSimilarity));
        SkillMatchResult skillMatch = SkillMatcher.match(
                job.requiredSkills(),
                job.niceToHaveSkills(),
                candidate.skills()
        );
        double expScore = ExperienceScorer.score(candidate.yearsExperience(), job.minYearsExperience());
        double eduScore = EducationScorer.score(candidate.education(), job.minEducation());

        ScoringWeights w = job.weights();
        double weighted = (w.skills() * skillMatch.score())
                + (w.experience() * expScore)
                + (w.education() * eduScore)
                + (w.textSimilarity() * clampedSimilarity);
        double finalScore = roundTwoDecimals(Math.max(0.0, Math.min(100.0, weighted * 100.0)));

        return new ScoringOutcome(
                candidate.applicationId(),
                job.jobId(),
                job.version(),
                finalScore,
                roundFourDecimals(skillMatch.score()),
                roundFourDecimals(expScore),
                roundFourDecimals(eduScore),
                roundFourDecimals(clampedSimilarity),
                skillMatch.matchedSkills(),
                skillMatch.missingSkills(),
                skillMatch.hasMissingMustHave()
        );
    }

    private static double roundTwoDecimals(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static double roundFourDecimals(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}
