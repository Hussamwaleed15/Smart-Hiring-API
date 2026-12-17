package com.smarthiring.redis;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
 * Regression for a feed observed on the running stack as {@code …, 49, 51, 50}: sequence reservation and append were
 * two separate Redis calls. Runs concurrent writers (the same counter the scoring script increments) against a real
 * Redis and requires the feed to be exactly 1..N in list order.
 */
@Tag("integration")
class RedisChangeFeedAppenderIntegrationTest {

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

    @Test
    void concurrentAppendsKeepOneGaplessIncreasingSequenceInFeedOrder() throws Exception {
        long jobId = 7201L;
        ObjectMapper mapper = new ObjectMapper();
        RedisChangeFeedAppender appender = new RedisChangeFeedAppender(template, RedisKeySchema.DEFAULT, mapper);

        int threads = 8;
        int perThread = 100;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int thread = t;
            futures.add(pool.submit(() -> {
                start.await();
                for (int i = 0; i < perThread; i++) {
                    appender.append(jobId, thread % 2 == 0 ? "DECISION_CHANGED" : "JOB_UPDATED",
                            "2026-12-17T00:00:00Z", Map.of("application_id", "a-" + thread + "-" + i, "note", "q\"uote"));
                }
                return null;
            }));
        }
        start.countDown();
        for (var f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        List<String> feed = template.opsForList().range(RedisKeySchema.DEFAULT.jobChanges(jobId), 0, -1);
        assertThat(feed).hasSize(threads * perThread);
        long expected = 1;
        for (String raw : feed) {
            JsonNode node = mapper.readTree(raw);
            assertThat(node.get("seq").isNumber()).as(raw).isTrue();
            assertThat(node.get("seq").asLong()).as("feed order").isEqualTo(expected++);
            assertThat(node.get("note").asText()).isEqualTo("q\"uote");
        }
        assertThat(template.opsForHash().get(RedisKeySchema.DEFAULT.job(jobId), "change_seq"))
                .isEqualTo(String.valueOf(threads * perThread));
    }
}
