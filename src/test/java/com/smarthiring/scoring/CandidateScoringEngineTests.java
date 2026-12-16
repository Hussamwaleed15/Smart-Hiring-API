package com.smarthiring.scoring;

import com.smarthiring.applications.EducationLevel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CandidateScoringEngineTests {

    private final CandidateScoringEngine engine = new CandidateScoringEngine();

    @Test
    void matchesExactApiContractWorkedExample() {
        JobScoringProfile job = new JobScoringProfile(
                2001L,
                1,
                "Build high-throughput event pipelines with Kafka and Redis",
                List.of(
                        new RequiredSkill("python", 5, true),
                        new RequiredSkill("kafka", 3, false),
                        new RequiredSkill("redis", 2, false)
                ),
                List.of("docker", "kubernetes"),
                3.0,
                EducationLevel.BACHELOR,
                ScoringWeights.DEFAULT
        );
        ScoringCandidateInput candidate = new ScoringCandidateInput(
                "run1-2001-000042",
                List.of("python", "redis", "docker"),
                5.0,
                EducationLevel.MASTER,
                "Backend engineer, 5 years. Python, Redis, Docker."
        );

        ScoringOutcome outcome = engine.scoreWithTextSimilarity(job, candidate, 0.4);

        assertThat(outcome.score()).isEqualTo(71.5);
        assertThat(outcome.skillsScore()).isEqualTo(0.67);
        assertThat(outcome.experienceScore()).isEqualTo(1.0);
        assertThat(outcome.educationScore()).isEqualTo(1.0);
        assertThat(outcome.textSimilarityScore()).isEqualTo(0.4);
        assertThat(outcome.knockedOut()).isFalse();
        assertThat(outcome.matchedSkills()).containsExactly("python", "redis", "docker");
        assertThat(outcome.missingSkills()).containsExactly("kafka", "kubernetes");
    }

    @Test
    void zeroTextSimilarityWeightProducesFullyDeterministicScore() {
        JobScoringProfile job = new JobScoringProfile(
                2002L,
                2,
                "Backend Java role",
                List.of(new RequiredSkill("java", 4, true), new RequiredSkill("postgresql", 1, false)),
                List.of(),
                4.0,
                EducationLevel.BACHELOR,
                new ScoringWeights(0.60, 0.25, 0.15, 0.0)
        );
        ScoringCandidateInput candidate = new ScoringCandidateInput(
                "app-det-1",
                List.of("Java", "postgres"),
                2.0,
                EducationLevel.BACHELOR,
                "Completely unrelated text"
        );

        ScoringOutcome outcome = engine.score(job, candidate);

        assertThat(outcome.textSimilarityScore()).isEqualTo(0.0);
        assertThat(outcome.score()).isEqualTo(87.5);
        assertThat(outcome.knockedOut()).isFalse();
    }

    @Test
    void missingMustHaveSkillMarksKnockedOutWhileStillComputingScore() {
        JobScoringProfile job = new JobScoringProfile(
                2003L,
                1,
                "Python Kafka engineer",
                List.of(
                        new RequiredSkill("python", 5, true),
                        new RequiredSkill("kafka", 5, false)
                ),
                List.of(),
                2.0,
                EducationLevel.NONE,
                new ScoringWeights(0.50, 0.30, 0.20, 0.0)
        );
        ScoringCandidateInput candidate = new ScoringCandidateInput(
                "app-ko-1",
                List.of("kafka"),
                5.0,
                EducationLevel.MASTER,
                "Kafka expert"
        );

        ScoringOutcome outcome = engine.score(job, candidate);

        assertThat(outcome.knockedOut()).isTrue();
        assertThat(outcome.score()).isEqualTo(75.0);
        assertThat(outcome.missingSkills()).containsExactly("python");
    }

    @Test
    void invalidScoringWeightsThrowIllegalArgumentException() {
        assertThatThrownBy(() -> new ScoringWeights(0.50, 0.30, 0.30, 0.10))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
