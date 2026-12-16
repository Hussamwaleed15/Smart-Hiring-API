package com.smarthiring.applications;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CvTextParserTests {

    private final CvTextParser parser = new CvTextParser();
    private final ApplicationProfileResolutionService resolutionService = new ApplicationProfileResolutionService(parser);

    @Test
    void extractsWholeWordSkillsAndAliasesWithoutFalseSubstrings() {
        String cv = "Good developer using JS, Node.js, K8s, Postgres, C#, and Python. MongoDB experience.";
        ExtractedCvData data = parser.parse(cv, List.of("fastapi"));

        assertThat(data.skills())
                .contains("javascript", "nodejs", "kubernetes", "postgresql", "csharp", "python", "mongodb")
                .doesNotContain("go", "java", "fastapi");
    }

    @Test
    void extractsCustomJobSkillsWholeWord() {
        String cv = "Built services with FastAPI and Terraform on GCP.";
        ExtractedCvData data = parser.parse(cv, List.of("FastAPI", "Terraform"));

        assertThat(data.skills()).contains("fastapi", "terraform");
    }

    @Test
    void extractsYearsOfExperienceAndHighestEducation() {
        String cv = "BSc Computer Science, M.Sc. Distributed Systems. 4.5+ years building Kafka pipelines.";
        ExtractedCvData data = parser.parse(cv);

        assertThat(data.yearsExperience()).isEqualByComparingTo(new BigDecimal("4.5"));
        assertThat(data.education()).isEqualTo(EducationLevel.MASTER);

        ExtractedCvData phd = parser.parse("Ph.D. in Machine Learning with 8 yrs of research.");
        assertThat(phd.education()).isEqualTo(EducationLevel.PHD);
        assertThat(phd.yearsExperience()).isEqualByComparingTo(new BigDecimal("8"));

        ExtractedCvData none = parser.parse("Enthusiastic graduate looking for opportunities.");
        assertThat(none.education()).isEqualTo(EducationLevel.NONE);
        assertThat(none.yearsExperience()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void structuredFieldsAlwaysOverrideCvTextWhileNullFallsBackToCvExtraction() {
        Instant now = Instant.parse("2026-12-16T00:00:00Z");

        ApplicationSubmissionRequest minimal = new ApplicationSubmissionRequest(
                "app-1",
                new CandidateDto("Omar", "omar@example.com", null, null),
                "Python and Kafka engineer with 6 years experience and BSc Computer Science.",
                null,
                null,
                null,
                null
        );
        ResolvedApplicationProfile fromCv = resolutionService.resolve(minimal, List.of("python", "kafka"), now);
        assertThat(fromCv.effectiveSkills()).contains("python", "kafka");
        assertThat(fromCv.effectiveYearsExperience()).isEqualByComparingTo(new BigDecimal("6"));
        assertThat(fromCv.effectiveEducation()).isEqualTo(EducationLevel.BACHELOR);

        ApplicationSubmissionRequest explicitOverride = new ApplicationSubmissionRequest(
                "app-2",
                new CandidateDto("Omar", "omar@example.com", null, null),
                "Python and Kafka engineer with 6 years experience and PhD Computer Science.",
                List.of(),
                BigDecimal.ZERO,
                "NONE",
                null
        );
        ResolvedApplicationProfile overridden = resolutionService.resolve(explicitOverride, List.of("python"), now);
        assertThat(overridden.effectiveSkills()).isEmpty();
        assertThat(overridden.effectiveYearsExperience()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(overridden.effectiveEducation()).isEqualTo(EducationLevel.NONE);
    }
}
