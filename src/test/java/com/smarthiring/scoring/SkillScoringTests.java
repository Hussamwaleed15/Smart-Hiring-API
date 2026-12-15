package com.smarthiring.scoring;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class SkillScoringTests {

    @ParameterizedTest
    @CsvSource({
            "js, javascript",
            "JS, javascript",
            "'  js  ', javascript",
            "ts, typescript",
            "K8S, kubernetes",
            "Postgres, postgresql",
            "node, nodejs",
            "Node.JS, nodejs",
            "nodejs, nodejs",
            "Golang, go",
            "C#, csharp",
            "csharp, csharp",
            "  Python  , python"
    })
    void normalizesCaseWhitespaceAndAliasesDeterministically(String raw, String expected) {
        assertThat(SkillNormalizer.normalize(raw)).isEqualTo(expected);
    }

    @Test
    void doesNotPerformSubstringMatching() {
        // java must not match javascript; c must not match csharp; go must not match mongodb
        List<RequiredSkill> required = List.of(
                new RequiredSkill("javascript", 5, true),
                new RequiredSkill("csharp", 3, false),
                new RequiredSkill("go", 2, false)
        );

        SkillMatchResult result = SkillMatcher.match(required, List.of(), List.of("java", "c", "mongodb"));

        assertThat(result.score()).isCloseTo(0.0, within(1e-9));
        assertThat(result.matchedSkills()).isEmpty();
        assertThat(result.missingSkills()).containsExactly("javascript", "csharp", "go");
        assertThat(result.missingMustHaveSkills()).containsExactly("javascript");
        assertThat(result.hasMissingMustHave()).isTrue();
    }

    @Test
    void matchesContractWorkedExampleExactly() {
        // Contract worked example:
        // required: python (5, must_have), kafka (3), redis (2); nice: docker, kubernetes
        // candidate: python, redis, docker -> required=0.70, nice=0.50, skills=0.67
        List<RequiredSkill> required = List.of(
                new RequiredSkill("Python", 5, true),
                new RequiredSkill("kafka", 3, false),
                new RequiredSkill("REDIS", 2, false)
        );
        List<String> nice = List.of("Docker", "k8s");
        List<String> candidate = List.of("  python ", "redis", "docker");

        SkillMatchResult result = SkillMatcher.match(required, nice, candidate);

        assertThat(result.requiredFraction()).isCloseTo(0.70, within(1e-9));
        assertThat(result.niceFraction()).isCloseTo(0.50, within(1e-9));
        assertThat(result.score()).isCloseTo(0.67, within(1e-9));
        assertThat(result.matchedSkills()).containsExactly("python", "redis", "docker");
        assertThat(result.missingSkills()).containsExactly("kafka", "kubernetes");
        assertThat(result.missingMustHaveSkills()).isEmpty();
        assertThat(result.hasMissingMustHave()).isFalse();
    }

    @Test
    void deduplicatesCandidateAliasesWithoutDoubleCounting() {
        List<RequiredSkill> required = List.of(
                new RequiredSkill("js", 4, true),
                new RequiredSkill("postgres", 4, false),
                new RequiredSkill("k8s", 2, false)
        );
        List<String> candidate = List.of("JS", "javascript", "  js ", "node.js", "Node");

        SkillMatchResult result = SkillMatcher.match(required, List.of("nodejs"), candidate);

        assertThat(result.requiredFraction()).isCloseTo(0.40, within(1e-9));
        assertThat(result.niceFraction()).isCloseTo(1.0, within(1e-9));
        assertThat(result.score()).isCloseTo(0.85 * 0.40 + 0.15 * 1.0, within(1e-9));
        assertThat(result.matchedSkills()).containsExactly("javascript", "nodejs");
        assertThat(result.missingSkills()).containsExactly("postgresql", "kubernetes");
    }

    @Test
    void usesRequiredFractionDirectlyWhenNoNiceToHaveSkillsExist() {
        List<RequiredSkill> required = List.of(
                new RequiredSkill("golang", 5, true),
                new RequiredSkill("c#", 5, false)
        );

        SkillMatchResult result = SkillMatcher.match(required, List.of(), List.of("go"));

        assertThat(result.requiredFraction()).isCloseTo(0.50, within(1e-9));
        assertThat(result.niceFraction()).isCloseTo(0.0, within(1e-9));
        assertThat(result.score()).isCloseTo(0.50, within(1e-9));
        assertThat(result.matchedSkills()).containsExactly("go");
        assertThat(result.missingSkills()).containsExactly("csharp");
        assertThat(result.hasMissingMustHave()).isFalse();
    }

    @Test
    void handlesEmptyAndNullInputsDeterministically() {
        assertThat(SkillNormalizer.normalize(null)).isEmpty();
        assertThat(SkillNormalizer.normalize("   ")).isEmpty();
        assertThat(SkillNormalizer.normalizeAll(Arrays.asList(null, "", "  ", "JS", "js")))
                .isEqualTo(Set.of("javascript"));

        SkillMatchResult emptyAll = SkillMatcher.match(List.of(), List.of(), List.of());
        assertThat(emptyAll.score()).isCloseTo(0.0, within(1e-9));
        assertThat(emptyAll.matchedSkills()).isEmpty();
        assertThat(emptyAll.missingSkills()).isEmpty();
        assertThat(emptyAll.hasMissingMustHave()).isFalse();

        List<RequiredSkill> required = List.of(new RequiredSkill("python", 5, true));
        SkillMatchResult emptyCandidate = SkillMatcher.match(required, List.of("docker"), null);
        assertThat(emptyCandidate.score()).isCloseTo(0.0, within(1e-9));
        assertThat(emptyCandidate.missingMustHaveSkills()).containsExactly("python");
        assertThat(emptyCandidate.hasMissingMustHave()).isTrue();
    }

    @Test
    void rejectsInvalidRequiredSkillDefinitions() {
        assertThatThrownBy(() -> new RequiredSkill("   ", 3, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RequiredSkill("python", 0, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RequiredSkill("python", 6, false))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
