package com.smarthiring.redis;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.Ports;
import com.smarthiring.config.SmartHiringProperties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real Redis 7.4 integration tests using Testcontainers (requires Docker).
 * Covers authentication, AOF configuration, command timeouts, connection pool saturation/recovery,
 * container restart persistence, and PostgreSQL rebuild hook rehearsal.
 */
@Tag("integration")
class RedisInfrastructureIntegrationTests {
    private static final String TEST_PASSWORD = "m1t04-integration-secret";

    private static GenericContainer<?> redis;

    @BeforeAll
    static void startRedis() {
        redis = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
                .withExposedPorts(6379)
                .withCommand(
                        "redis-server",
                        "--appendonly", "yes",
                        "--appendfsync", "everysec",
                        "--requirepass", TEST_PASSWORD
                )
                .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*", 1));
        redis.start();
    }

    @AfterAll
    static void stopRedis() {
        if (redis != null) {
            redis.stop();
        }
    }

    private static int currentMappedPort() {
        var inspect = redis.getDockerClient().inspectContainerCmd(redis.getContainerId()).exec();
        Ports.Binding[] bindings = inspect.getNetworkSettings().getPorts().getBindings().get(ExposedPort.tcp(6379));
        if (bindings != null && bindings.length > 0 && bindings[0].getHostPortSpec() != null) {
            return Integer.parseInt(bindings[0].getHostPortSpec());
        }
        return redis.getMappedPort(6379);
    }

    private static LettuceConnectionFactory buildFactory(
            String password,
            Duration commandTimeout,
            int maxActive,
            Duration maxWait
    ) {
        var props = new SmartHiringProperties.Redis(
                redis.getHost(),
                currentMappedPort(),
                password,
                0,
                Duration.ofSeconds(2),
                commandTimeout,
                new SmartHiringProperties.Redis.Pool(maxActive, maxActive, 0, maxWait)
        );
        LettuceConnectionFactory factory = RedisInfrastructureConfiguration.createConnectionFactory(props);
        factory.afterPropertiesSet();
        return factory;
    }

    @Test
    void authenticatedClientConnectsVerifiesAofAndReadsWritesContractKeys() {
        LettuceConnectionFactory factory = buildFactory(TEST_PASSWORD, Duration.ofSeconds(2), 4, Duration.ofMillis(500));
        try {
            StringRedisTemplate template = new StringRedisTemplate(factory);
            RedisHealthProbe probe = new RedisHealthProbe(template);
            RedisKeySchema schema = RedisKeySchema.DEFAULT;

            assertThat(probe.ping()).isEqualTo("PONG");
            assertThat(probe.isHealthy()).isTrue();
            assertThat(probe.aofEnabled()).isTrue();

            String jobKey = schema.job(1001L);
            template.opsForHash().put(jobKey, "title", "Backend Engineer");
            template.opsForHash().put(jobKey, "status", "OPEN");

            assertThat(template.opsForHash().get(jobKey, "title")).isEqualTo("Backend Engineer");
            assertThat(template.opsForHash().get(jobKey, "status")).isEqualTo("OPEN");
        } finally {
            factory.destroy();
        }
    }

    @Test
    void unauthenticatedAndWrongPasswordClientsAreRejected() {
        LettuceConnectionFactory noAuthFactory = buildFactory("", Duration.ofSeconds(2), 2, Duration.ofMillis(300));
        LettuceConnectionFactory wrongAuthFactory = buildFactory("wrong-password", Duration.ofSeconds(2), 2, Duration.ofMillis(300));
        try {
            RedisHealthProbe noAuthProbe = new RedisHealthProbe(new StringRedisTemplate(noAuthFactory));
            RedisHealthProbe wrongAuthProbe = new RedisHealthProbe(new StringRedisTemplate(wrongAuthFactory));

            assertThatThrownBy(noAuthProbe::ping).isInstanceOf(RuntimeException.class);
            assertThat(noAuthProbe.isHealthy()).isFalse();

            assertThatThrownBy(wrongAuthProbe::ping).isInstanceOf(RuntimeException.class);
            assertThat(wrongAuthProbe.isHealthy()).isFalse();
        } finally {
            noAuthFactory.destroy();
            wrongAuthFactory.destroy();
        }
    }

    @Test
    void poolSaturationFailsFastAndRecoversWhenConnectionsAreReleased() {
        LettuceConnectionFactory factory = buildFactory(TEST_PASSWORD, Duration.ofSeconds(2), 2, Duration.ofMillis(150));
        RedisConnection c1 = null;
        RedisConnection c2 = null;
        try {
            c1 = factory.getConnection();
            c2 = factory.getConnection();
            assertThat(c1.ping()).isEqualTo("PONG");
            assertThat(c2.ping()).isEqualTo("PONG");

            long startNanos = System.nanoTime();
            assertThatThrownBy(() -> {
                try (RedisConnection saturated = factory.getConnection()) {
                    saturated.ping();
                }
            }).isInstanceOf(RuntimeException.class);
            long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            assertThat(elapsedMs).isGreaterThanOrEqualTo(100L).isLessThan(2000L);

            // Release borrowed connections and verify the pool recovers cleanly.
            c1.close();
            c1 = null;
            c2.close();
            c2 = null;

            try (RedisConnection recovered = factory.getConnection()) {
                assertThat(recovered.ping()).isEqualTo("PONG");
            }
        } finally {
            if (c1 != null) {
                c1.close();
            }
            if (c2 != null) {
                c2.close();
            }
            factory.destroy();
        }
    }

    @Test
    void commandTimeoutInterruptsSlowBlockingCommand() {
        LettuceConnectionFactory factory = buildFactory(TEST_PASSWORD, Duration.ofMillis(250), 2, Duration.ofMillis(300));
        try {
            StringRedisTemplate template = new StringRedisTemplate(factory);
            long startNanos = System.nanoTime();
            assertThatThrownBy(() -> template.opsForList().leftPop("m1t04:never-populated-list", Duration.ofSeconds(3)))
                    .isInstanceOf(QueryTimeoutException.class);
            long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            assertThat(elapsedMs).isLessThan(2500L);
        } finally {
            factory.destroy();
        }
    }

    @Test
    void aofDataSurvivesRedisContainerRestart() throws Exception {
        RedisKeySchema schema = RedisKeySchema.DEFAULT;
        String key = schema.job(2002L);

        LettuceConnectionFactory beforeFactory = buildFactory(TEST_PASSWORD, Duration.ofSeconds(2), 2, Duration.ofMillis(500));
        try {
            StringRedisTemplate template = new StringRedisTemplate(beforeFactory);
            template.opsForHash().put(key, "title", "Platform Engineer");
            template.opsForHash().put(key, "status", "OPEN");
            // Wait slightly over 1s so appendfsync=everysec flushes to disk before restart.
            Thread.sleep(1200L);
        } finally {
            beforeFactory.destroy();
        }

        redis.getDockerClient().restartContainerCmd(redis.getContainerId()).exec();

        // Poll until the restarted container accepts authenticated PING on its live mapped port.
        LettuceConnectionFactory afterFactory = null;
        long deadline = System.currentTimeMillis() + 15_000L;
        while (System.currentTimeMillis() < deadline) {
            try {
                LettuceConnectionFactory candidate = buildFactory(TEST_PASSWORD, Duration.ofSeconds(2), 2, Duration.ofMillis(500));
                if (new RedisHealthProbe(new StringRedisTemplate(candidate)).isHealthy()) {
                    afterFactory = candidate;
                    break;
                }
                candidate.destroy();
            } catch (RuntimeException ignored) {
                // Container still restarting
            }
            Thread.sleep(250L);
        }

        assertThat(afterFactory).as("Redis did not recover within 15s after restart").isNotNull();
        try {
            StringRedisTemplate template = new StringRedisTemplate(afterFactory);
            assertThat(template.opsForHash().get(key, "title")).isEqualTo("Platform Engineer");
            assertThat(template.opsForHash().get(key, "status")).isEqualTo("OPEN");
        } finally {
            afterFactory.destroy();
        }
    }

    @Test
    void rebuildHookRehearsesRecoveryFromDurablePostgresSourceAfterCacheLoss() {
        LettuceConnectionFactory factory = buildFactory(TEST_PASSWORD, Duration.ofSeconds(2), 4, Duration.ofMillis(500));
        try {
            StringRedisTemplate template = new StringRedisTemplate(factory);
            RedisKeySchema schema = RedisKeySchema.DEFAULT;
            RedisRebuildHook rebuildHook = new RedisRebuildHook(template);

            // Simulate total Redis cache loss.
            template.execute((RedisCallback<Void>) connection -> {
                connection.serverCommands().flushDb();
                return null;
            });
            assertThat(template.hasKey(schema.job(3001L))).isFalse();
            assertThat(template.hasKey(schema.jobsIds())).isFalse();

            // Stubbed durable PostgreSQL snapshot source (no ranking math or Lua scripts).
            RedisRebuildSource durablePostgresStub = keys -> List.of(
                    new RedisRebuildEntry.HashEntry(
                            keys.job(3001L),
                            Map.of("title", "Data Engineer", "status", "OPEN", "version", "1"),
                            null
                    ),
                    new RedisRebuildEntry.HashEntry(
                            keys.job(3002L),
                            Map.of("title", "Closed Role", "status", "CLOSED", "version", "2"),
                            RedisKeySchema.CLOSED_JOB_TTL
                    ),
                    new RedisRebuildEntry.HashEntry(
                            keys.application("app-3001"),
                            Map.of("job_id", "3001", "name", "Candidate One", "processing_status", "SCORED"),
                            null
                    ),
                    new RedisRebuildEntry.SetEntry(keys.jobsIds(), Set.of("3001", "3002"), null),
                    new RedisRebuildEntry.SetEntry(keys.jobsOpen(), Set.of("3001"), null),
                    new RedisRebuildEntry.StringEntry(keys.jobTop(3001L), "[]", null)
            );

            RedisRebuildResult result = rebuildHook.rebuild(durablePostgresStub, schema);

            assertThat(result.keysRestored()).isEqualTo(6);
            assertThat(result.keysSkipped()).isEqualTo(0);
            assertThat(template.opsForHash().get(schema.job(3001L), "title")).isEqualTo("Data Engineer");
            assertThat(template.opsForHash().get(schema.application("app-3001"), "processing_status")).isEqualTo("SCORED");
            assertThat(template.opsForSet().members(schema.jobsIds())).containsExactlyInAnyOrder("3001", "3002");
            assertThat(template.opsForSet().members(schema.jobsOpen())).containsExactly("3001");
            assertThat(template.opsForValue().get(schema.jobTop(3001L))).isEqualTo("[]");
            Long closedTtl = template.getExpire(schema.job(3002L));
            assertThat(closedTtl).isNotNull().isGreaterThan(0L);
        } finally {
            factory.destroy();
        }
    }
}
