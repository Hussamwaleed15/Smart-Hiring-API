package com.smarthiring.applications;

import com.smarthiring.redis.RedisKeySchema;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
class ApplicationDeduplicationIntegrationTests {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine")
            .withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;

    @BeforeAll
    static void setUp() {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(
                REDIS.getHost(),
                REDIS.getMappedPort(6379)
        );
        connectionFactory = new LettuceConnectionFactory(config);
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();
    }

    @AfterAll
    static void tearDown() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void concurrentHsetnxAllowsExactlyOneWinnerForSameEmail() throws Exception {
        RedisKeySchema schema = new RedisKeySchema("m3test");
        RedisApplicationDeduplicationStore store = new RedisApplicationDeduplicationStore(
                redisTemplate, schema, new ApplicationJsonCodec()
        );

        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<EmailReservationStatus>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String appId = "race-app-" + i;
                tasks.add(() -> store.reserve(3001L, "race@example.com", appId));
            }
            List<Future<EmailReservationStatus>> futures = pool.invokeAll(tasks);
            int reserved = 0;
            int duplicates = 0;
            for (Future<EmailReservationStatus> future : futures) {
                EmailReservationStatus status = future.get();
                if (status == EmailReservationStatus.RESERVED) {
                    reserved++;
                } else if (status == EmailReservationStatus.DUPLICATE_EMAIL) {
                    duplicates++;
                }
            }
            assertThat(reserved).isEqualTo(1);
            assertThat(duplicates).isEqualTo(threads - 1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void queuedStubIsImmediatelyReadableAndIdempotentReplayDetected() {
        RedisKeySchema schema = new RedisKeySchema("m3stub");
        RedisApplicationDeduplicationStore store = new RedisApplicationDeduplicationStore(
                redisTemplate, schema, new ApplicationJsonCodec()
        );

        assertThat(store.reserve(3002L, "sara@example.com", "app-3002-1"))
                .isEqualTo(EmailReservationStatus.RESERVED);

        store.writeQueuedStub(new QueuedApplicationStub(
                "app-3002-1",
                3002L,
                1,
                "Sara Ali",
                "sara@example.com",
                null,
                "Cairo",
                List.of("python", "redis"),
                5.0,
                "MASTER",
                Instant.parse("2026-12-16T00:00:00Z")
        ));

        Map<Object, Object> stored = redisTemplate.opsForHash().entries(schema.application("app-3002-1"));
        assertThat(stored.get("processing_status")).isEqualTo("QUEUED");
        assertThat(stored.get("decision")).isEqualTo("NEW");
        assertThat(redisTemplate.opsForHash().get(schema.job(3002L), "received")).isEqualTo("1");
        assertThat(redisTemplate.opsForHash().get(schema.job(3002L), "queued")).isEqualTo("1");

        assertThat(store.reserve(3002L, "sara@example.com", "app-3002-1"))
                .isEqualTo(EmailReservationStatus.IDEMPOTENT_REPLAY);
    }
}
