package com.smarthiring.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageCodecTests {
    private static final ObjectMapper JSON = new ObjectMapper();

    private static ApplicationMessage fullMessage() {
        return new ApplicationMessage("run1-2001-000042", 2001L,
                new Candidate("Omar Hassan", "omar@example.com", "+20100000000", "Cairo"),
                "Python developer, 4 years with Kafka...", List.of("python", "kafka"), 4.5, "BACHELOR",
                Instant.parse("2025-02-01T09:12:00Z"), Instant.parse("2025-02-01T09:12:05Z"));
    }

    private static final String MINIMAL = """
            {"application_id":"a1","job_id":2001,"candidate":{"name":"Omar","email":"o@example.com"},
             "cv_text":"cv","received_at":"2025-02-01T09:12:05Z"}""";

    @Test
    void applicationSurvivesARoundTrip() {
        ApplicationMessage original = fullMessage();
        assertEquals(original, MessageCodec.decodeApplication(MessageCodec.encode(original)));
    }

    @Test
    void jsonUsesTheFieldNamesOfTheContract() throws Exception {
        JsonNode json = JSON.readTree(MessageCodec.encode(fullMessage()));
        for (String field : List.of("application_id", "job_id", "candidate", "cv_text", "skills",
                "years_experience", "education", "submitted_at", "received_at")) {
            assertTrue(json.has(field), "missing field " + field);
        }
        assertEquals("omar@example.com", json.get("candidate").get("email").asText());
        assertEquals("2025-02-01T09:12:05Z", json.get("received_at").asText());
        assertEquals(2001, json.get("job_id").asLong());
    }

    @Test
    void absentOptionalFieldsAreOmittedNotWrittenAsNull() throws Exception {
        ApplicationMessage minimal = MessageCodec.decodeApplication(MINIMAL.getBytes(StandardCharsets.UTF_8));
        JsonNode json = JSON.readTree(MessageCodec.encode(minimal));
        assertFalse(json.has("skills"));
        assertFalse(json.has("years_experience"));
        assertFalse(json.has("education"));
        assertFalse(json.has("submitted_at"));
        assertFalse(json.get("candidate").has("phone"));
    }

    @Test
    void skillsNotDeclaredAndSkillsDeclaredEmptyStayDifferent() {
        ApplicationMessage notDeclared = MessageCodec.decodeApplication(MINIMAL.getBytes(StandardCharsets.UTF_8));
        ApplicationMessage declaredEmpty = MessageCodec.decodeApplication(
                MessageCodec.encode(new ApplicationMessage("a1", 2001L, notDeclared.candidate(), "cv", List.of(),
                        null, null, null, notDeclared.receivedAt())));
        assertNull(notDeclared.skills());
        assertEquals(List.of(), declaredEmpty.skills());
    }

    @Test
    void timestampWithoutTimezoneIsReadAsUtc() {
        String json = MINIMAL.replace("\"cv_text\":\"cv\"", "\"cv_text\":\"cv\",\"submitted_at\":\"2025-02-01T20:00:00\"");
        ApplicationMessage message = MessageCodec.decodeApplication(json.getBytes(StandardCharsets.UTF_8));
        assertEquals(Instant.parse("2025-02-01T20:00:00Z"), message.submittedAt());
    }

    @Test
    void timestampWithOffsetIsConvertedToUtc() {
        String json = MINIMAL.replace("\"cv_text\":\"cv\"", "\"cv_text\":\"cv\",\"submitted_at\":\"2025-02-01T22:00:00+02:00\"");
        ApplicationMessage message = MessageCodec.decodeApplication(json.getBytes(StandardCharsets.UTF_8));
        assertEquals(Instant.parse("2025-02-01T20:00:00Z"), message.submittedAt());
    }

    @Test
    void unknownFieldsAreIgnoredSoProducersCanAddFields() {
        String json = MINIMAL.replace("\"cv_text\":\"cv\"", "\"cv_text\":\"cv\",\"new_field\":{\"x\":1}");
        assertEquals("a1", MessageCodec.decodeApplication(json.getBytes(StandardCharsets.UTF_8)).applicationId());
    }

    @Test
    void arabicAndEmojiTextSurvivesTheRoundTrip() {
        ApplicationMessage original = new ApplicationMessage("a1", 1L, new Candidate("أحمد", "a@example.com", null, null),
                "مطور جافا لديه خبرة ٥ سنوات 🚀", null, null, null, null, Instant.parse("2025-02-01T09:12:05Z"));
        assertEquals(original, MessageCodec.decodeApplication(MessageCodec.encode(original)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"application_id", "job_id", "candidate", "cv_text", "received_at"})
    void aMissingRequiredFieldIsRejected(String field) throws Exception {
        var node = (com.fasterxml.jackson.databind.node.ObjectNode) JSON.readTree(MINIMAL);
        node.remove(field);
        assertThrows(MessageFormatException.class, () -> MessageCodec.decodeApplication(JSON.writeValueAsBytes(node)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"name", "email"})
    void aCandidateWithoutNameOrEmailIsRejected(String field) throws Exception {
        var node = (com.fasterxml.jackson.databind.node.ObjectNode) JSON.readTree(MINIMAL);
        ((com.fasterxml.jackson.databind.node.ObjectNode) node.get("candidate")).remove(field);
        assertThrows(MessageFormatException.class, () -> MessageCodec.decodeApplication(JSON.writeValueAsBytes(node)));
    }

    @Test
    void aBlankApplicationIdIsRejected() {
        String json = MINIMAL.replace("\"a1\"", "\"  \"");
        assertThrows(MessageFormatException.class, () -> MessageCodec.decodeApplication(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void malformedEmptyAndNullPayloadsAreRejected() {
        assertThrows(MessageFormatException.class, () -> MessageCodec.decodeApplication("{not json".getBytes(StandardCharsets.UTF_8)));
        assertThrows(MessageFormatException.class, () -> MessageCodec.decodeApplication(new byte[0]));
        assertThrows(MessageFormatException.class, () -> MessageCodec.decodeApplication(null));
        assertThrows(MessageFormatException.class, () -> MessageCodec.decodeApplication("[]".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void aBadTimestampIsRejected() {
        String json = MINIMAL.replace("2025-02-01T09:12:05Z", "yesterday");
        assertThrows(MessageFormatException.class, () -> MessageCodec.decodeApplication(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void rescoreMatchesTheContractExample() throws Exception {
        byte[] bytes = MessageCodec.encode(new RescoreMessage(2001L, 2L));
        assertEquals(JSON.readTree("{\"job_id\":2001,\"version\":2}"), JSON.readTree(bytes));
        assertEquals(new RescoreMessage(2001L, 2L), MessageCodec.decodeRescore(bytes));
    }

    @Test
    void rescoreWithoutVersionIsRejected() {
        assertThrows(MessageFormatException.class,
                () -> MessageCodec.decodeRescore("{\"job_id\":2001}".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void schemaVersionHeaderIsCheckedWhenPresent() {
        MessageCodec.requireSupportedVersion(null);
        MessageCodec.requireSupportedVersion("1");
        assertThrows(MessageFormatException.class, () -> MessageCodec.requireSupportedVersion("2"));
        assertThrows(MessageFormatException.class, () -> MessageCodec.requireSupportedVersion("abc"));
        assertThrows(MessageFormatException.class, () -> MessageCodec.requireSupportedVersion(""));
    }
}
