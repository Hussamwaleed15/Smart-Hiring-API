package com.smarthiring.applications;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicationContractValidationTests {

    @Test
    void acceptsMinimalValidSingleSubmission() {
        var request = new ApplicationSubmissionRequest(
                null,
                new CandidateDto("Omar Hassan", "omar@example.com", null, null),
                "Python developer, 4 years with Kafka",
                null,
                null,
                null,
                null
        );

        assertThatCode(() -> ApplicationContractValidator.validateSingleSubmission(request))
                .doesNotThrowAnyException();
    }

    @Test
    void acceptsBoundaryValidLengthsAndNumericRanges() {
        var request = new ApplicationSubmissionRequest(
                "a".repeat(ApplicationLimits.APPLICATION_ID_MAX_LENGTH),
                new CandidateDto(
                        "N".repeat(ApplicationLimits.CANDIDATE_NAME_MAX_LENGTH),
                        "user@example.com",
                        "1".repeat(ApplicationLimits.CANDIDATE_PHONE_MAX_LENGTH),
                        "C".repeat(ApplicationLimits.CANDIDATE_LOCATION_MAX_LENGTH)
                ),
                "x".repeat(ApplicationLimits.CV_TEXT_MAX_LENGTH),
                List.of("python", "kafka"),
                BigDecimal.valueOf(60),
                "PHD",
                "2025-02-01T20:00:00"
        );

        assertThatCode(() -> ApplicationContractValidator.validateSingleSubmission(request))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsBlankOrOversizedCandidateAndApplicationFields() {
        var missingCandidate = new ApplicationSubmissionRequest(
                "app-1", null, "CV text", null, null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(missingCandidate),
                422, ApplicationErrorCode.INVALID_APPLICATION);

        var oversizedId = new ApplicationSubmissionRequest(
                "a".repeat(65),
                new CandidateDto("Sara", "sara@example.com", null, null),
                "CV text", null, null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(oversizedId),
                422, ApplicationErrorCode.INVALID_APPLICATION);

        var oversizedName = new ApplicationSubmissionRequest(
                "app-2",
                new CandidateDto("N".repeat(121), "sara@example.com", null, null),
                "CV text", null, null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(oversizedName),
                422, ApplicationErrorCode.INVALID_APPLICATION);

        var blankCv = new ApplicationSubmissionRequest(
                "app-3",
                new CandidateDto("Sara", "sara@example.com", null, null),
                "   ", null, null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(blankCv),
                422, ApplicationErrorCode.INVALID_APPLICATION);

        var nullByteCv = new ApplicationSubmissionRequest(
                "app-4",
                new CandidateDto("Sara", "sara@example.com", null, null),
                "Python\u0000developer", null, null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(nullByteCv),
                422, ApplicationErrorCode.INVALID_APPLICATION);
    }

    @Test
    void rejectsOversizedCvTextWith413CvTooLarge() {
        var request = new ApplicationSubmissionRequest(
                "app-413",
                new CandidateDto("Sara Ali", "sara@example.com", null, null),
                "x".repeat(ApplicationLimits.CV_TEXT_MAX_LENGTH + 1),
                null, null, null, null
        );

        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(request),
                413, ApplicationErrorCode.CV_TOO_LARGE);
    }

    @Test
    void rejectsInvalidEmailSkillsEducationAndExperienceWithSpecific422Codes() {
        var invalidEmail = new ApplicationSubmissionRequest(
                "app-e1",
                new CandidateDto("Sara", "not-an-email", null, null),
                "CV text", null, null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(invalidEmail),
                422, ApplicationErrorCode.INVALID_EMAIL);

        var invalidSkills = new ApplicationSubmissionRequest(
                "app-s1",
                new CandidateDto("Sara", "sara@example.com", null, null),
                "CV text", List.of("python", "  "), null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(invalidSkills),
                422, ApplicationErrorCode.INVALID_SKILLS);

        var negativeExperience = new ApplicationSubmissionRequest(
                "app-x1",
                new CandidateDto("Sara", "sara@example.com", null, null),
                "CV text", null, new BigDecimal("-0.1"), null, null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(negativeExperience),
                422, ApplicationErrorCode.INVALID_EXPERIENCE);

        var excessiveExperience = new ApplicationSubmissionRequest(
                "app-x2",
                new CandidateDto("Sara", "sara@example.com", null, null),
                "CV text", null, new BigDecimal("60.1"), null, null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(excessiveExperience),
                422, ApplicationErrorCode.INVALID_EXPERIENCE);

        var invalidEducation = new ApplicationSubmissionRequest(
                "app-ed1",
                new CandidateDto("Sara", "sara@example.com", null, null),
                "CV text", null, null, "DIPLOMA", null);
        assertContractError(() -> ApplicationContractValidator.validateSingleSubmission(invalidEducation),
                422, ApplicationErrorCode.INVALID_EDUCATION);
    }

    @Test
    void validatesUploadFileSizeMimeAndExtensionBoundaries() {
        var validPdf = new ApplicationUploadRequest(
                "sara_cv.pdf", "application/pdf", ApplicationLimits.CV_FILE_MAX_BYTES,
                "Sara Ali", "sara@example.com", "+20100000000", "Cairo", "run1-2001-1");
        assertThatCode(() -> ApplicationContractValidator.validateUploadRequest(validPdf))
                .doesNotThrowAnyException();

        var validDocx = new ApplicationUploadRequest(
                "cv.DOCX",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                1024, "Sara Ali", "sara@example.com", null, null, null);
        assertThatCode(() -> ApplicationContractValidator.validateUploadRequest(validDocx))
                .doesNotThrowAnyException();

        var validTxtWithCharset = new ApplicationUploadRequest(
                "resume.txt", "text/plain; charset=utf-8", 512,
                "Sara Ali", "sara@example.com", null, null, null);
        assertThatCode(() -> ApplicationContractValidator.validateUploadRequest(validTxtWithCharset))
                .doesNotThrowAnyException();

        var oversizedUpload = new ApplicationUploadRequest(
                "big.pdf", "application/pdf", ApplicationLimits.CV_FILE_MAX_BYTES + 1,
                "Sara Ali", "sara@example.com", null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateUploadRequest(oversizedUpload),
                413, ApplicationErrorCode.CV_TOO_LARGE);

        var unsupportedMime = new ApplicationUploadRequest(
                "photo.png", "image/png", 1024,
                "Sara Ali", "sara@example.com", null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateUploadRequest(unsupportedMime),
                415, ApplicationErrorCode.UNSUPPORTED_CV_TYPE);

        var mismatchedExtension = new ApplicationUploadRequest(
                "script.exe", "application/pdf", 1024,
                "Sara Ali", "sara@example.com", null, null, null);
        assertContractError(() -> ApplicationContractValidator.validateUploadRequest(mismatchedExtension),
                415, ApplicationErrorCode.UNSUPPORTED_CV_TYPE);
    }

    @Test
    void validatesBatchSizeAndBodyLimits() {
        var item = new ApplicationSubmissionRequest(
                "app-1",
                new CandidateDto("Sara Ali", "sara@example.com", null, null),
                "CV text", null, null, null, null);

        var maxValidBatch = new BatchApplicationRequest(repeatItem(item, ApplicationLimits.BATCH_MAX_SIZE));
        assertThatCode(() -> ApplicationContractValidator.validateBatchRequest(
                maxValidBatch, ApplicationLimits.BATCH_MAX_BODY_BYTES))
                .doesNotThrowAnyException();

        var emptyBatch = new BatchApplicationRequest(List.of());
        assertContractError(() -> ApplicationContractValidator.validateBatchRequest(emptyBatch, 128),
                422, ApplicationErrorCode.INVALID_APPLICATION);

        var tooManyItems = new BatchApplicationRequest(repeatItem(item, ApplicationLimits.BATCH_MAX_SIZE + 1));
        assertContractError(() -> ApplicationContractValidator.validateBatchRequest(tooManyItems, 1024),
                413, ApplicationErrorCode.BATCH_TOO_LARGE);

        var tooLargeBody = new BatchApplicationRequest(List.of(item));
        assertContractError(() -> ApplicationContractValidator.validateBatchRequest(
                        tooLargeBody, ApplicationLimits.BATCH_MAX_BODY_BYTES + 1),
                413, ApplicationErrorCode.BATCH_TOO_LARGE);
    }

    @Test
    void enforcesApplicationViewQueuedAndKnockedOutInvariants() {
        var validQueued = new ApplicationViewResponse(
                "run1-2001-1", 2001L,
                new CandidateDto("Omar", "omar@example.com", null, null),
                List.of(), BigDecimal.ZERO, EducationLevel.NONE,
                ProcessingStatus.QUEUED, null, null, null, null, null,
                false, ApplicationDecision.NEW, 1, null,
                Instant.parse("2025-02-01T09:15:00Z"), null
        );
        assertThatCode(() -> ApplicationContractValidator.validateApplicationView(validQueued))
                .doesNotThrowAnyException();

        var invalidQueuedWithScore = new ApplicationViewResponse(
                "run1-2001-2", 2001L,
                new CandidateDto("Omar", "omar@example.com", null, null),
                List.of(), BigDecimal.ZERO, EducationLevel.NONE,
                ProcessingStatus.QUEUED, BigDecimal.valueOf(50), null, null, null, null,
                false, ApplicationDecision.NEW, 1, null,
                Instant.parse("2025-02-01T09:15:00Z"), null
        );
        assertContractError(() -> ApplicationContractValidator.validateApplicationView(invalidQueuedWithScore),
                422, ApplicationErrorCode.INVALID_APPLICATION);

        var invalidKnockedOutWithRank = new ApplicationViewResponse(
                "run1-2001-3", 2001L,
                new CandidateDto("Sara", "sara@example.com", null, null),
                List.of("redis"), BigDecimal.valueOf(5), EducationLevel.MASTER,
                ProcessingStatus.SCORED, BigDecimal.valueOf(45), 10,
                new ScoreBreakdownDto(BigDecimal.valueOf(0.2), BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ZERO),
                List.of("redis"), List.of("python"),
                true, ApplicationDecision.NEW, 1, 1,
                Instant.parse("2025-02-01T09:15:00Z"), Instant.parse("2025-02-01T09:15:01Z")
        );
        assertContractError(() -> ApplicationContractValidator.validateApplicationView(invalidKnockedOutWithRank),
                422, ApplicationErrorCode.INVALID_APPLICATION);
    }

    private static List<ApplicationSubmissionRequest> repeatItem(ApplicationSubmissionRequest item, int count) {
        List<ApplicationSubmissionRequest> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(item);
        }
        return list;
    }

    private static void assertContractError(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable action,
            int expectedHttpStatus,
            ApplicationErrorCode expectedCode
    ) {
        assertThatThrownBy(action)
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var contractException = (ApplicationContractException) ex;
                    assertThat(contractException.httpStatus()).isEqualTo(expectedHttpStatus);
                    assertThat(contractException.errorCode()).isEqualTo(expectedCode);
                    assertThat(contractException.response().status()).isEqualTo("error");
                    assertThat(contractException.response().code()).isEqualTo(expectedCode.code());
                });
    }
}
