package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LeaderboardQueryAndContractTest {

    private final ObjectMapper objectMapper = new RankingConfiguration().rankingObjectMapper();

    @Test
    void validatesQueryBoundsAndNormalizesSkillAliases() {
        LeaderboardQuery query = LeaderboardQuery.builder(2001L)
                .limit(50)
                .offset(10)
                .minScore(70)
                .decisionParam("shortlisted")
                .skills(List.of(" JS ", "K8S", "Node.js", "C#", "Golang", "Postgres", "ts"))
                .includeKnockedOut(true)
                .includeBreakdown(true)
                .build();

        assertEquals(Decision.SHORTLISTED, query.decision().orElseThrow());
        assertEquals(
                Set.of("javascript", "kubernetes", "nodejs", "csharp", "go", "postgresql", "typescript"),
                query.requiredSkills()
        );

        assertThrows(InvalidLeaderboardQueryException.class, () -> LeaderboardQuery.builder(2001L).limit(0).build());
        assertThrows(InvalidLeaderboardQueryException.class, () -> LeaderboardQuery.builder(2001L).limit(501).build());
        assertThrows(InvalidLeaderboardQueryException.class, () -> LeaderboardQuery.builder(2001L).offset(-1).build());
        assertThrows(InvalidLeaderboardQueryException.class, () -> LeaderboardQuery.builder(2001L).minScore(new BigDecimal("-0.01")).build());
        assertThrows(InvalidLeaderboardQueryException.class, () -> LeaderboardQuery.builder(2001L).minScore(new BigDecimal("100.01")).build());
        assertThrows(InvalidLeaderboardQueryException.class, () -> LeaderboardQuery.builder(2001L).decisionParam("bogus").build());
    }

    @Test
    void serializesRoute12ResponseWithAndWithoutBreakdownAndNullRankForKnockedOut() throws Exception {
        LeaderboardEntry ranked = new LeaderboardEntry(
                1,
                "run1-2001-000042",
                "Sara Ali",
                71.5,
                Decision.NEW,
                1,
                null,
                null,
                null
        );
        LeaderboardEntry knockedOut = new LeaderboardEntry(
                null,
                "run1-2001-000099",
                "Candidate run1-2001-000099",
                65.0,
                Decision.REJECTED,
                1,
                new ScoreBreakdown(0.5, 1.0, 1.0, 0.2),
                List.of("python"),
                List.of("kafka")
        );

        LeaderboardResponse response = new LeaderboardResponse(
                2001L,
                1,
                42L,
                Instant.parse("2025-02-01T09:14:31Z"),
                100L,
                98L,
                95L,
                20,
                0,
                List.of(ranked, knockedOut)
        );

        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(response));
        assertEquals(2001L, json.get("job_id").asLong());
        assertEquals(1, json.get("job_version").asInt());
        assertEquals(42L, json.get("change_seq").asLong());
        assertEquals("2025-02-01T09:14:31Z", json.get("generated_at").asText());
        assertEquals(95L, json.get("total_ranked").asLong());

        JsonNode first = json.get("entries").get(0);
        assertEquals(1, first.get("rank").asInt());
        assertFalse(first.has("breakdown"));
        assertFalse(first.has("matched_skills"));
        assertFalse(first.has("missing_skills"));

        JsonNode second = json.get("entries").get(1);
        assertTrue(second.has("rank"));
        assertTrue(second.get("rank").isNull());
        assertEquals(0.2, second.get("breakdown").get("text_similarity").asDouble());
        assertEquals("python", second.get("matched_skills").get(0).asText());
        assertEquals("kafka", second.get("missing_skills").get(0).asText());
    }
}
