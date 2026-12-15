package com.smarthiring.applications;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicationStructuredDataPrecedenceTests {

    @Test
    void structuredFieldsAlwaysOverrideCvExtractedValues() {
        var request = new ApplicationSubmissionRequest(
                "run1-2001-000042",
                new CandidateDto("  Sara Ali  ", "  Sara.Ali@Example.COM  ", "+20100000000", "Cairo"),
                "Senior Java developer with 10 years experience and PhD",
                List.of("python", "redis"),
                BigDecimal.valueOf(3),
                "BACHELOR",
                "2025-02-01T20:00:00"
        );
        var extractedFromCv = new ExtractedCvData(
                List.of("java", "kafka", "docker"),
                BigDecimal.valueOf(10),
                EducationLevel.PHD
        );
        Instant fallbackNow = Instant.parse("2025-02-01T21:00:00Z");

        ResolvedApplicationProfile resolved = ApplicationStructuredDataResolver.resolve(
                request, extractedFromCv, fallbackNow);

        assertThat(resolved.candidateName()).isEqualTo("Sara Ali");
        assertThat(resolved.normalizedEmail()).isEqualTo("sara.ali@example.com");
        assertThat(resolved.effectiveSkills()).containsExactly("python", "redis");
        assertThat(resolved.effectiveYearsExperience()).isEqualByComparingTo("3");
        assertThat(resolved.effectiveEducation()).isEqualTo(EducationLevel.BACHELOR);
        assertThat(resolved.submittedAt()).isEqualTo(Instant.parse("2025-02-01T20:00:00Z"));
    }

    @Test
    void explicitEmptySkillsAndZeroExperienceStillOverrideCvExtractedValues() {
        var request = new ApplicationSubmissionRequest(
                null,
                new CandidateDto("Omar Hassan", "omar@example.com", null, null),
                "Python and Kafka developer with 7 years and Master degree",
                List.of(),
                BigDecimal.ZERO,
                "NONE",
                null
        );
        var extractedFromCv = new ExtractedCvData(
                List.of("python", "kafka"),
                BigDecimal.valueOf(7),
                EducationLevel.MASTER
        );
        Instant fallbackNow = Instant.parse("2025-02-01T12:00:00Z");

        ResolvedApplicationProfile resolved = ApplicationStructuredDataResolver.resolve(
                request, extractedFromCv, fallbackNow);

        assertThat(resolved.effectiveSkills()).isEmpty();
        assertThat(resolved.effectiveYearsExperience()).isEqualByComparingTo("0");
        assertThat(resolved.effectiveEducation()).isEqualTo(EducationLevel.NONE);
        assertThat(resolved.submittedAt()).isEqualTo(fallbackNow);
    }

    @Test
    void omittedStructuredFieldsFallBackToExtractedCvValuesAndDefaults() {
        var request = new ApplicationSubmissionRequest(
                null,
                new CandidateDto("Omar Hassan", "omar@example.com", null, null),
                "Python developer, 4 years with Kafka, BSc Computer Science",
                null,
                null,
                null,
                null
        );
        var extractedFromCv = new ExtractedCvData(
                List.of("python", "kafka"),
                BigDecimal.valueOf(4),
                EducationLevel.BACHELOR
        );
        Instant fallbackNow = Instant.parse("2025-02-01T12:00:00Z");

        ResolvedApplicationProfile withExtracted = ApplicationStructuredDataResolver.resolve(
                request, extractedFromCv, fallbackNow);
        assertThat(withExtracted.effectiveSkills()).containsExactly("python", "kafka");
        assertThat(withExtracted.effectiveYearsExperience()).isEqualByComparingTo("4");
        assertThat(withExtracted.effectiveEducation()).isEqualTo(EducationLevel.BACHELOR);

        ResolvedApplicationProfile withoutExtracted = ApplicationStructuredDataResolver.resolve(
                request, null, fallbackNow);
        assertThat(withoutExtracted.effectiveSkills()).isEmpty();
        assertThat(withoutExtracted.effectiveYearsExperience()).isEqualByComparingTo("0");
        assertThat(withoutExtracted.effectiveEducation()).isEqualTo(EducationLevel.NONE);
    }

    @Test
    void explicitJsonNullOptionalFieldsResolveSameAsOmittedFallback() {
        var codec = new ApplicationJsonCodec();
        ApplicationSubmissionRequest explicitNulls = codec.readSingleSubmission("""
                {
                  "candidate": { "name": "Omar Hassan", "email": "omar@example.com" },
                  "cv_text": "Python developer, 4 years, BSc",
                  "skills": null,
                  "years_experience": null,
                  "education": null
                }
                """);
        var extractedFromCv = new ExtractedCvData(
                List.of("python"),
                BigDecimal.valueOf(4),
                EducationLevel.BACHELOR
        );
        Instant fallbackNow = Instant.parse("2025-02-01T12:00:00Z");

        ResolvedApplicationProfile resolved = ApplicationStructuredDataResolver.resolve(
                explicitNulls, extractedFromCv, fallbackNow);

        assertThat(resolved.effectiveSkills()).containsExactly("python");
        assertThat(resolved.effectiveYearsExperience()).isEqualByComparingTo("4");
        assertThat(resolved.effectiveEducation()).isEqualTo(EducationLevel.BACHELOR);

        ResolvedApplicationProfile resolvedDefaults = ApplicationStructuredDataResolver.resolve(
                explicitNulls, null, fallbackNow);
        assertThat(resolvedDefaults.effectiveSkills()).isEmpty();
        assertThat(resolvedDefaults.effectiveYearsExperience()).isEqualByComparingTo("0");
        assertThat(resolvedDefaults.effectiveEducation()).isEqualTo(EducationLevel.NONE);
    }

    @Test
    void explicitJsonEmptyZeroAndNoneOverrideExtractedCvValues() {
        var codec = new ApplicationJsonCodec();
        ApplicationSubmissionRequest explicitOverrides = codec.readSingleSubmission("""
                {
                  "candidate": { "name": "Omar Hassan", "email": "omar@example.com" },
                  "cv_text": "Senior Python developer, 8 years, PhD",
                  "skills": [],
                  "years_experience": 0,
                  "education": "NONE"
                }
                """);
        var extractedFromCv = new ExtractedCvData(
                List.of("python", "kafka"),
                BigDecimal.valueOf(8),
                EducationLevel.PHD
        );
        Instant fallbackNow = Instant.parse("2025-02-01T12:00:00Z");

        ResolvedApplicationProfile resolved = ApplicationStructuredDataResolver.resolve(
                explicitOverrides, extractedFromCv, fallbackNow);

        assertThat(resolved.effectiveSkills()).isEmpty();
        assertThat(resolved.effectiveYearsExperience()).isEqualByComparingTo("0");
        assertThat(resolved.effectiveEducation()).isEqualTo(EducationLevel.NONE);
    }

    @Test
    void requiredFieldsRejectExplicitJsonNull() {
        var codec = new ApplicationJsonCodec();

        ApplicationSubmissionRequest nullCandidate = codec.readSingleSubmission(
                "{\"candidate\": null, \"cv_text\": \"Python developer\"}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateSingleSubmission(nullCandidate))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(422);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_APPLICATION);
                });

        ApplicationSubmissionRequest nullName = codec.readSingleSubmission(
                "{\"candidate\": {\"name\": null, \"email\": \"sara@example.com\"}, \"cv_text\": \"Python developer\"}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateSingleSubmission(nullName))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(422);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_APPLICATION);
                });

        ApplicationSubmissionRequest nullEmail = codec.readSingleSubmission(
                "{\"candidate\": {\"name\": \"Sara\", \"email\": null}, \"cv_text\": \"Python developer\"}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateSingleSubmission(nullEmail))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(422);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_EMAIL);
                });

        ApplicationSubmissionRequest nullCvText = codec.readSingleSubmission(
                "{\"candidate\": {\"name\": \"Sara\", \"email\": \"sara@example.com\"}, \"cv_text\": null}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateSingleSubmission(nullCvText))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(422);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_APPLICATION);
                });

        ApplicationSubmissionRequest nullSkillEntry = codec.readSingleSubmission(
                "{\"candidate\": {\"name\": \"Sara\", \"email\": \"sara@example.com\"}, \"cv_text\": \"Python\", \"skills\": [\"python\", null]}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateSingleSubmission(nullSkillEntry))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(422);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_SKILLS);
                });

        BatchApplicationRequest nullApplications = codec.readBatchSubmission("{\"applications\": null}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateBatchRequest(nullApplications, 24))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(400);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_BODY);
                });
    }

    @Test
    void preservesRawSubmittedSkillsAtM3BoundaryWithoutNormalizationOrDeduplication() {
        var codec = new ApplicationJsonCodec();
        ApplicationSubmissionRequest request = codec.readSingleSubmission("""
                {
                  "candidate": { "name": "Nour Adel", "email": "nour@example.com" },
                  "cv_text": "Full-stack engineer",
                  "skills": ["JS", "javascript", "Node.js", "nodejs", "k8s", "Postgres", "golang", "C#"]
                }
                """);
        ResolvedApplicationProfile resolved = ApplicationStructuredDataResolver.resolve(
                request, ExtractedCvData.EMPTY, Instant.parse("2025-02-01T12:00:00Z"));

        assertThat(resolved.effectiveSkills()).containsExactly(
                "JS", "javascript", "Node.js", "nodejs", "k8s", "Postgres", "golang", "C#");
    }
}
