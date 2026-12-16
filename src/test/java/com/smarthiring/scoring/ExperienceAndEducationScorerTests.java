package com.smarthiring.scoring;

import com.smarthiring.applications.EducationLevel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class ExperienceAndEducationScorerTests {

    @Test
    void experienceScoreCapsAtOneAndHandlesZeroRequirement() {
        assertThat(ExperienceScorer.score(0.0, 0.0)).isEqualTo(1.0);
        assertThat(ExperienceScorer.score(5.0, 0.0)).isEqualTo(1.0);
        assertThat(ExperienceScorer.score(0.0, 3.0)).isEqualTo(0.0);
        assertThat(ExperienceScorer.score(1.5, 3.0)).isCloseTo(0.5, within(1e-9));
        assertThat(ExperienceScorer.score(3.0, 3.0)).isEqualTo(1.0);
        assertThat(ExperienceScorer.score(12.0, 3.0)).isEqualTo(1.0);
        assertThat(ExperienceScorer.score(-1.0, 3.0)).isEqualTo(0.0);
    }

    @Test
    void experienceScoreRejectsNonFiniteInputs() {
        assertThatThrownBy(() -> ExperienceScorer.score(Double.NaN, 3.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExperienceScorer.score(3.0, Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void educationScoreFollowsContractHierarchy() {
        assertThat(EducationScorer.score(EducationLevel.NONE, EducationLevel.NONE)).isEqualTo(1.0);
        assertThat(EducationScorer.score(EducationLevel.NONE, EducationLevel.BACHELOR)).isEqualTo(0.0);
        assertThat(EducationScorer.score(EducationLevel.HIGH_SCHOOL, EducationLevel.BACHELOR))
                .isCloseTo(0.5, within(1e-9));
        assertThat(EducationScorer.score(EducationLevel.BACHELOR, EducationLevel.BACHELOR)).isEqualTo(1.0);
        assertThat(EducationScorer.score(EducationLevel.MASTER, EducationLevel.BACHELOR)).isEqualTo(1.0);
        assertThat(EducationScorer.score(EducationLevel.BACHELOR, EducationLevel.PHD))
                .isCloseTo(0.5, within(1e-9));
        assertThat(EducationScorer.score(EducationLevel.MASTER, EducationLevel.PHD))
                .isCloseTo(0.75, within(1e-9));
        assertThat(EducationScorer.score("MASTER", "BACHELOR")).isEqualTo(1.0);
        assertThat(EducationScorer.score((EducationLevel) null, EducationLevel.NONE)).isEqualTo(1.0);
    }
}
