package com.smarthiring.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * Runs the production atomic_score_update.lua against a real Redis 7.4 (the unit test uses a Java mirror).
 */
@Tag("integration")
class RedisAtomicScoreLuaIntegrationTest {

    private static GenericContainer<?> redis;
    private static LettuceConnectionFactory factory;
    private static StringRedisTemplate template;

    @BeforeAll
    static void start() {
        redis = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
                .withExposedPorts(6379)
                .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*", 1));
        redis.start();
        factory = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration(redis.getHost(), redis.getMappedPort(6379)));
        factory.afterPropertiesSet();
        template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
    }

    @AfterAll
    static void stop() {
        if (factory != null) {
            factory.destroy();
        }
        if (redis != null) {
            redis.stop();
        }
    }

    private static RankedApplicationRecord record(String id, long jobId, String score, int version, boolean ko) {
        return new RankedApplicationRecord(id, jobId, "Name " + id, new BigDecimal(score),
                Instant.parse("2026-12-16T09:00:00Z"), Decision.NEW, version, ko, Set.of("java"),
                new ScoreBreakdown(0.8, 0.9, 1.0, 0.5), new ArrayList<>(List.of("java")), List.of());
    }

    @Test
    void emitsApplicationScoredThenTopChangedAndRejectsStaleVersions() {
        long jobId = 7101L;
        template.opsForHash().put("job:" + jobId, "version", "2");
        template.opsForHash().put("job:" + jobId, "top_n", "3");
        RedisAtomicScoreUpdater updater = new RedisAtomicScoreUpdater(template, new ObjectMapper());

        AtomicScoreUpdateResult first = updater.applyScoredApplication(record("lua-a", jobId, "91.50", 2, false),
                Instant.parse("2026-12-16T10:00:00Z"));
        assertThat(first.status()).isEqualTo(AtomicScoreUpdateStatus.APPLIED_NEW);
        assertThat(first.changeSeq()).isEqualTo(2L);

        List<String> changes = template.opsForList().range("job:" + jobId + ":changes", 0, -1);
        assertThat(changes).hasSize(2);
        assertThat(changes.get(0)).contains("\"type\":\"APPLICATION_SCORED\"", "\"application_id\":\"lua-a\"",
                "\"rank\":1", "\"knocked_out\":false", "\"seq\":1");
        assertThat(changes.get(1)).contains("\"type\":\"TOP_CHANGED\"", "\"seq\":2");

        // A knocked-out candidate gets rank null and does not change the top list.
        AtomicScoreUpdateResult ko = updater.applyScoredApplication(record("lua-ko", jobId, "10.00", 2, true),
                Instant.parse("2026-12-16T10:01:00Z"));
        assertThat(ko.topChanged()).isFalse();
        List<String> afterKo = template.opsForList().range("job:" + jobId + ":changes", 0, -1);
        assertThat(afterKo).hasSize(3);
        assertThat(afterKo.get(2)).contains("\"application_id\":\"lua-ko\"", "\"rank\":null", "\"knocked_out\":true");

        // An older scoring event can never overwrite a newer version.
        AtomicScoreUpdateResult stale = updater.applyScoredApplication(record("lua-a", jobId, "10.00", 1, false),
                Instant.parse("2026-12-16T10:02:00Z"));
        assertThat(stale.status()).isEqualTo(AtomicScoreUpdateStatus.IGNORED_STALE_VERSION);
        assertThat(new BigDecimal(String.valueOf(template.opsForHash().get("app:lua-a", "score")))).isEqualByComparingTo("91.50");
        assertThat(template.opsForList().size("job:" + jobId + ":changes")).isEqualTo(3L);
        assertThat(template.opsForHash().get("job:" + jobId, "scored")).isEqualTo("2");
    }
}
