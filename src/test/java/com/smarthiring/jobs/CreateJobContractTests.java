package com.smarthiring.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CreateJobContractTests {
    static final String MINIMAL = """
            {"job_id":2001,"title":"Developer","description":"Build APIs","required_skills":[{"name":"java"}]}
            """;

    private final CreateJobService service = mock(CreateJobService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new CreateJobController(service, new ObjectMapper())).build();
    }

    static ResultActions create(MockMvc mvc, String json) throws Exception {
        return mvc.perform(post("/api/v1/jobs").contentType("application/json").content(json));
    }

    @Test
    void minimalValidRequestReturnsExactCreatedResponse() throws Exception {
        create(mvc, MINIMAL).andExpect(status().isCreated())
                .andExpect(content().json("""
                        {"status":"created","job_id":2001,"version":1}
                        """, true));
    }

    @Test
    void malformedJsonReturnsInvalidJson() throws Exception {
        assertError("{", 400, "INVALID_JSON");
        assertError(MINIMAL + "{}", 400, "INVALID_JSON");
    }

    @Test
    void invalidJobReturnsUnprocessableEntity() throws Exception {
        assertError(MINIMAL.replace("Developer", ""), 422, "INVALID_JOB");
        assertError(MINIMAL.replace("[{\"name\":\"java\"}]", "[]"), 422, "INVALID_JOB");
        assertError(withField("\"top_n\":101"), 422, "INVALID_JOB");
        assertError(withField("\"closes_at\":\"not-a-date\""), 422, "INVALID_JOB");
    }

    @Test
    void invalidWeightsReturnInvalidWeights() throws Exception {
        assertError(withField("\"weights\":{\"skills\":1}"), 422, "INVALID_WEIGHTS");
        assertError(withField("\"weights\":{\"skills\":0.5011,\"experience\":0.2,\"education\":0.1,\"text_similarity\":0.2}"),
                422, "INVALID_WEIGHTS");
    }

    @Test
    void rejectsWeightsOutsideIndividualBoundsOrSumTolerance() throws Exception {
        for (String weights : new String[]{
                weights("-0.1", "0.5", "0.5", "0.1"),
                weights("1.01", "0", "-0.01", "0"),
                weights("1.2", "-0.2", "0", "0"),
                weights("1.001", "0", "0", "0"),
                weights("0.9989", "0", "0", "0"),
                weights("1", "0.0011", "0", "0"),
                "{\"skills\":1}", "null"}) {
            create(mvc, withField("\"weights\":" + weights))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(content().json("""
                            {"status":"error","code":"INVALID_WEIGHTS","message":"invalid scoring weights"}
                            """, true));
        }
        verifyNoInteractions(service);
    }

    @Test
    void acceptsInclusiveIndividualAndSumBoundaries() throws Exception {
        for (String weights : new String[]{
                weights("1", "0", "0", "0"),
                weights("0.999", "0", "0", "0"),
                weights("1", "0.001", "0", "0")}) {
            create(mvc, withField("\"weights\":" + weights)).andExpect(status().isCreated());
        }
    }

    static String weights(String skills, String experience, String education, String textSimilarity) {
        return """
                {"skills":%s,"experience":%s,"education":%s,"text_similarity":%s}
                """.formatted(skills, experience, education, textSimilarity);
    }

    @Test
    void invalidBodiesAndFieldTypesAreRejected() throws Exception {
        for (String body : new String[]{"", "null", "[]"}) assertError(body, 400, "INVALID_BODY");
        assertError(MINIMAL.replace("2001", "\"2001\""), 400, "VALIDATION_ERROR");
        assertError(MINIMAL.replace("\"job_id\":2001,", ""), 400, "VALIDATION_ERROR");
        assertError(withField("\"remote\":null"), 400, "VALIDATION_ERROR");
    }

    @Test
    void acceptsBoundaryValuesAndRejectsOutOfRangeNestedFields() throws Exception {
        String thirty = String.join(",", java.util.Collections.nCopies(30, "{\"name\":\"java\",\"weight\":5}"));
        String nice = String.join(",", java.util.Collections.nCopies(30, "\"java\""));
        String large = withField("\"nice_to_have_skills\":[" + nice + "]").replace("Developer", "x".repeat(200))
                .replace("{\"name\":\"java\"}", thirty);
        create(mvc, large).andExpect(status().isCreated());
        create(mvc, withField("\"top_n\":1,\"nice_to_have_skills\":[]").replace("Developer", "x"))
                .andExpect(status().isCreated());
        org.mockito.Mockito.clearInvocations(service);
        assertError(MINIMAL.replace("Developer", "x".repeat(201)), 422, "INVALID_JOB");
        assertError(large.replace(thirty, thirty + ",{\"name\":\"java\"}"), 422, "INVALID_JOB");
        assertError(large.replace(nice, nice + ",\"java\""), 422, "INVALID_JOB");
        assertError(MINIMAL.replace("\"name\":\"java\"", "\"name\":\"java\",\"weight\":6"), 422, "INVALID_JOB");
        assertError(MINIMAL.replace("\"name\":\"java\"", "\"name\":\"java\",\"weight\":0"), 422, "INVALID_JOB");
        assertError(withField("\"top_n\":0"), 422, "INVALID_JOB");
        assertError(withField("\"min_education\":\"UNKNOWN\""), 422, "INVALID_JOB");
    }

    @Test
    void validEducationValuesAndOffsetTimestampsAreAccepted() throws Exception {
        for (String education : new String[]{"NONE", "HIGH_SCHOOL", "BACHELOR", "MASTER", "PHD"}) {
            create(mvc, withField("\"min_education\":\"" + education
                    + "\",\"closes_at\":\"2027-03-01T23:00:00+03:00\""))
                    .andExpect(status().isCreated());
        }
    }

    @Test
    void exactToleranceAndSignedIdsAreAccepted() throws Exception {
        for (String skills : new String[]{"0.499", "0.501"}) {
            create(mvc, withField("\"weights\":{\"skills\":" + skills
                    + ",\"experience\":0.2,\"education\":0.1,\"text_similarity\":0.2}")
                    .replace("2001", "-9223372036854775808")).andExpect(status().isCreated());
        }
    }

    static String withField(String field) {
        return MINIMAL.stripTrailing().replaceFirst("}$", "," + field + "}");
    }

    private void assertError(String body, int status, String code) throws Exception {
        create(mvc, body).andExpect(status().is(status)).andExpect(jsonPath("$.status").value("error"))
                .andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.message").isString());
        verifyNoInteractions(service);
    }
}
