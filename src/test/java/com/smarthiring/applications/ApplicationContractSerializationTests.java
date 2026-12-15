package com.smarthiring.applications;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicationContractSerializationTests {
    private final ApplicationJsonCodec codec = new ApplicationJsonCodec();
    private final ObjectMapper mapper = ApplicationJsonCodec.createContractObjectMapper();

    @Test
    void deserializesAndValidatesFullAndMinimalSingleRequestFixtures() throws IOException {
        String fullJson = loadFixture("single-request-full.json");
        ApplicationSubmissionRequest full = codec.readSingleSubmission(fullJson);
        ApplicationContractValidator.validateSingleSubmission(full);

        assertThat(full.applicationId()).isEqualTo("run1-2001-000042");
        assertThat(full.candidate().name()).isEqualTo("Sara Ali");
        assertThat(full.skills()).containsExactly("python", "redis", "docker");
        assertThat(full.yearsExperience()).isEqualByComparingTo("5");
        assertThat(full.education()).isEqualTo("MASTER");

        String minimalJson = loadFixture("single-request-minimal.json");
        ApplicationSubmissionRequest minimal = codec.readSingleSubmission(minimalJson);
        ApplicationContractValidator.validateSingleSubmission(minimal);

        assertThat(minimal.applicationId()).isNull();
        assertThat(minimal.skills()).isNull();
        assertThat(minimal.yearsExperience()).isNull();
        assertThat(minimal.education()).isNull();
    }

    @Test
    void serializesAcceptedAndDuplicateResponsesMatchingContractFixtures() throws IOException {
        JsonNode expectedAccepted = mapper.readTree(loadFixture("accepted-response.json"));
        JsonNode actualAccepted = mapper.readTree(codec.writeJson(
                ApplicationAcceptedResponse.accepted("run1-2001-000042")));
        assertThat(actualAccepted).isEqualTo(expectedAccepted);
        assertThat(actualAccepted.has("duplicate")).isFalse();

        JsonNode expectedDuplicate = mapper.readTree(loadFixture("accepted-duplicate-response.json"));
        JsonNode actualDuplicate = mapper.readTree(codec.writeJson(
                ApplicationAcceptedResponse.duplicate("run1-2001-000042")));
        assertThat(actualDuplicate).isEqualTo(expectedDuplicate);
    }

    @Test
    void serializesBatchResponseAndCapsReportedErrorsAtTen() throws IOException {
        JsonNode expectedBatch = mapper.readTree(loadFixture("batch-response.json"));
        var batchResponse = BatchApplicationResponse.accepted(
                497, 1, 2,
                List.of(
                        BatchItemError.of(17, ApplicationErrorCode.DUPLICATE_APPLICATION),
                        BatchItemError.of(301, ApplicationErrorCode.INVALID_EMAIL)
                )
        );
        assertThat(mapper.readTree(codec.writeJson(batchResponse))).isEqualTo(expectedBatch);

        List<BatchItemError> fifteenErrors = IntStream.range(0, 15)
                .mapToObj(i -> BatchItemError.of(i, ApplicationErrorCode.INVALID_EMAIL))
                .toList();
        var capped = BatchApplicationResponse.accepted(0, 0, 15, fifteenErrors);
        assertThat(capped.errors()).hasSize(10);
        assertThat(capped.errors().get(0).index()).isEqualTo(0);
        assertThat(capped.errors().get(9).index()).isEqualTo(9);
    }

    @Test
    void roundTripsScoredAndQueuedApplicationViewFixtures() throws IOException {
        String scoredJson = loadFixture("application-view-scored.json");
        ApplicationViewResponse scored = codec.readApplicationView(scoredJson);
        ApplicationContractValidator.validateApplicationView(scored);
        assertThat(mapper.readTree(codec.writeJson(scored))).isEqualTo(mapper.readTree(scoredJson));

        String queuedJson = loadFixture("application-view-queued.json");
        ApplicationViewResponse queued = codec.readApplicationView(queuedJson);
        ApplicationContractValidator.validateApplicationView(queued);
        JsonNode serializedQueued = mapper.readTree(codec.writeJson(queued));
        assertThat(serializedQueued).isEqualTo(mapper.readTree(queuedJson));
        assertThat(serializedQueued.get("score").isNull()).isTrue();
        assertThat(serializedQueued.get("rank").isNull()).isTrue();
        assertThat(serializedQueued.get("breakdown").isNull()).isTrue();
        assertThat(serializedQueued.get("scored_at").isNull()).isTrue();
    }

    @Test
    void mapsMalformedJsonAndWrongFieldTypesTo400ErrorCodes() {
        assertThatThrownBy(() -> codec.readSingleSubmission("{\"candidate\": {"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(400);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_JSON);
                });

        assertThatThrownBy(() -> codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"hi\",\"years_experience\":\"five\"}"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(400);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_BODY);
                });

        assertThatThrownBy(() -> codec.readBatchSubmission("[]"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(400);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_BODY);
                });
    }

    @Test
    void rejectsDuplicateJsonPropertiesAndTrailingTokens() {
        assertThatThrownBy(() -> codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"a\",\"cv_text\":\"b\"}"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(400);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_JSON);
                });

        assertThatThrownBy(() -> codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"a\",\"extra\":1,\"extra\":2}"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(400);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_JSON);
                });

        assertThatThrownBy(() -> codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"a\"} trailing"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(400);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_JSON);
                });
    }

    @Test
    void ignoresUnknownJsonPropertiesInRequestDtosWhilePreservingStrictValidation() {
        ApplicationSubmissionRequest singleWithUnknowns = codec.readSingleSubmission("""
                {
                  "candidate": {
                    "name": "Sara Ali",
                    "email": "sara@example.com",
                    "unknown_candidate_flag": true
                  },
                  "cv_text": "Python and Kafka engineer",
                  "skills": ["python", "kafka"],
                  "years_experience": 4,
                  "education": "BACHELOR",
                  "unexpected_top_level": { "nested": [1, 2, 3] }
                }
                """);
        ApplicationContractValidator.validateSingleSubmission(singleWithUnknowns);
        assertThat(singleWithUnknowns.candidate().name()).isEqualTo("Sara Ali");
        assertThat(singleWithUnknowns.skills()).containsExactly("python", "kafka");

        BatchApplicationRequest batchWithUnknowns = codec.readBatchSubmission("""
                {
                  "batch_metadata": "ignored",
                  "applications": [
                    {
                      "candidate": { "name": "Omar", "email": "omar@example.com", "extra": 99 },
                      "cv_text": "Backend engineer",
                      "extra_item_field": "ignored"
                    }
                  ]
                }
                """);
        ApplicationContractValidator.validateBatchRequest(batchWithUnknowns, 256);
        ApplicationContractValidator.validateSingleSubmission(batchWithUnknowns.applications().get(0));

        // Unknown properties must NOT bypass required-field validation
        ApplicationSubmissionRequest missingRequiredWithUnknown = codec.readSingleSubmission(
                "{\"unexpected\": 123, \"candidate\": {\"name\": \"Sara\", \"email\": \"sara@example.com\"}}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateSingleSubmission(missingRequiredWithUnknown))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(422);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_APPLICATION);
                });

        BatchApplicationRequest missingApplicationsWithUnknown = codec.readBatchSubmission("{\"unexpected\": 123}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateBatchRequest(missingApplicationsWithUnknown, 32))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(400);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_BODY);
                });

        // Unknown properties must NOT relax validation of invalid known-field types, education, or ranges
        assertThatThrownBy(() -> codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"a\",\"years_experience\":\"five\",\"extra\":1}"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> assertThat(((ApplicationContractException) ex).errorCode())
                        .isEqualTo(ApplicationErrorCode.INVALID_BODY));

        ApplicationSubmissionRequest invalidEducationWithUnknown = codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"a\",\"education\":\"ASSOCIATE\",\"extra\":1}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateSingleSubmission(invalidEducationWithUnknown))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(422);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_EDUCATION);
                });

        ApplicationSubmissionRequest outOfRangeExpWithUnknown = codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"a\",\"years_experience\":61,\"extra\":1}");
        assertThatThrownBy(() -> ApplicationContractValidator.validateSingleSubmission(outOfRangeExpWithUnknown))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> {
                    var err = (ApplicationContractException) ex;
                    assertThat(err.httpStatus()).isEqualTo(422);
                    assertThat(err.errorCode()).isEqualTo(ApplicationErrorCode.INVALID_EXPERIENCE);
                });
    }

    @Test
    void rejectsNumericAndBooleanCoercionWhileAcceptingDecimalExperience() {
        assertThatThrownBy(() -> codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"a\",\"years_experience\":true}"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> assertThat(((ApplicationContractException) ex).errorCode())
                        .isEqualTo(ApplicationErrorCode.INVALID_BODY));

        assertThatThrownBy(() -> codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":123}"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> assertThat(((ApplicationContractException) ex).errorCode())
                        .isEqualTo(ApplicationErrorCode.INVALID_BODY));

        assertThatThrownBy(() -> codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"a\",\"skills\":\"python\"}"))
                .isInstanceOf(ApplicationContractException.class)
                .satisfies(ex -> assertThat(((ApplicationContractException) ex).errorCode())
                        .isEqualTo(ApplicationErrorCode.INVALID_BODY));

        ApplicationSubmissionRequest decimalExp = codec.readSingleSubmission(
                "{\"candidate\":{\"name\":\"Sara\",\"email\":\"sara@example.com\"},\"cv_text\":\"a\",\"years_experience\":4.5}");
        ApplicationContractValidator.validateSingleSubmission(decimalExp);
        assertThat(decimalExp.yearsExperience()).isEqualByComparingTo("4.5");
    }

    @Test
    void loadsAndValidatesAllM4HandoffFixtures() throws IOException {
        for (String name : List.of(
                "m4-handoff/m4-structured-override.json",
                "m4-handoff/m4-alias-and-duplicate-skills.json",
                "m4-handoff/m4-minimal-defaults.json",
                "m4-handoff/m4-zero-and-empty-override.json")) {
            ApplicationSubmissionRequest req = codec.readSingleSubmission(loadFixture(name));
            ApplicationContractValidator.validateSingleSubmission(req);
        }
    }

    @Test
    void errorResponseFormatAndHttpStatusMappingMatchContract() throws IOException {
        ApiErrorResponse error = ApiErrorResponse.of(ApplicationErrorCode.DUPLICATE_APPLICATION,
                "candidate email already applied to this job");
        JsonNode node = mapper.readTree(codec.writeJson(error));

        assertThat(node.get("status").asText()).isEqualTo("error");
        assertThat(node.get("code").asText()).isEqualTo("DUPLICATE_APPLICATION");
        assertThat(node.get("message").asText()).isEqualTo("candidate email already applied to this job");

        assertThat(ApplicationErrorCode.INVALID_JSON.httpStatus()).isEqualTo(400);
        assertThat(ApplicationErrorCode.UNAUTHORIZED.httpStatus()).isEqualTo(401);
        assertThat(ApplicationErrorCode.JOB_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(ApplicationErrorCode.APPLICATION_NOT_FOUND.httpStatus()).isEqualTo(404);
        assertThat(ApplicationErrorCode.DUPLICATE_APPLICATION.httpStatus()).isEqualTo(409);
        assertThat(ApplicationErrorCode.JOB_CLOSED.httpStatus()).isEqualTo(409);
        assertThat(ApplicationErrorCode.BATCH_TOO_LARGE.httpStatus()).isEqualTo(413);
        assertThat(ApplicationErrorCode.CV_TOO_LARGE.httpStatus()).isEqualTo(413);
        assertThat(ApplicationErrorCode.UNSUPPORTED_CV_TYPE.httpStatus()).isEqualTo(415);
        assertThat(ApplicationErrorCode.INVALID_EMAIL.httpStatus()).isEqualTo(422);
        assertThat(ApplicationErrorCode.RATE_LIMITED.httpStatus()).isEqualTo(429);
        assertThat(ApplicationErrorCode.UNAVAILABLE.httpStatus()).isEqualTo(503);
    }

    private String loadFixture(String fileName) throws IOException {
        String resourcePath = "/contracts/applications/" + fileName;
        try (InputStream stream = getClass().getResourceAsStream(resourcePath)) {
            assertThat(stream).as("fixture %s", resourcePath).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
