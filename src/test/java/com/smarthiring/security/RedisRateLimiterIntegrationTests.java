package com.smarthiring.security;

import com.smarthiring.config.SmartHiringProperties;
import com.smarthiring.redis.RedisInfrastructureConfiguration;
import com.smarthiring.redis.RedisKeySchema;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration")
class RedisRateLimiterIntegrationTests {
    private static GenericContainer<?> redis;
    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redisTemplate;

    @BeforeAll
    static void startRedis() {
        redis = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
                .withExposedPorts(6379)
                .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*", 1));
        redis.start();

        var redisProps = new SmartHiringProperties.Redis(
                redis.getHost(),
                redis.getMappedPort(6379),
                "",
                0,
                Duration.ofSeconds(2),
                Duration.ofSeconds(1),
                new SmartHiringProperties.Redis.Pool(8, 4, 1, Duration.ofMillis(500))
        );
        connectionFactory = RedisInfrastructureConfiguration.createConnectionFactory(redisProps);
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();
    }

    @AfterAll
    static void stopRedis() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
        if (redis != null) {
            redis.stop();
        }
    }

    @Test
    void enforcesAtomicTwentyRequestsPerSecondAndResetsAfterWindow() throws Exception {
        var limiter = new RedisRateLimiter(redisTemplate, new RedisKeySchema("it5"), 20, 1);

        for (int i = 1; i <= 20; i++) {
            RateLimitDecision decision = limiter.tryAcquire("198.51.100.10");
            assertThat(decision.allowed()).isTrue();
            assertThat(decision.currentCount()).isEqualTo(i);
        }

        RateLimitDecision blocked = limiter.tryAcquire("198.51.100.10");
        assertThat(blocked.allowed()).isFalse();
        assertThat(blocked.currentCount()).isEqualTo(21);
        assertThat(blocked.retryAfterSeconds()).isGreaterThanOrEqualTo(1L);

        RateLimitDecision otherIp = limiter.tryAcquire("198.51.100.11");
        assertThat(otherIp.allowed()).isTrue();

        Thread.sleep(1150L);

        RateLimitDecision afterWindow = limiter.tryAcquire("198.51.100.10");
        assertThat(afterWindow.allowed()).isTrue();
        assertThat(afterWindow.currentCount()).isEqualTo(1);
    }
}
