package com.smarthiring.system;

import com.smarthiring.config.SmartHiringProperties;
import com.smarthiring.redis.RedisHealthProbe;
import com.smarthiring.redis.RedisInfrastructureConfiguration;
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
class SystemHealthIntegrationTests {
    private static GenericContainer<?> redis;
    private static LettuceConnectionFactory connectionFactory;
    private static RedisHealthProbe redisHealthProbe;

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
        var template = new StringRedisTemplate(connectionFactory);
        template.afterPropertiesSet();
        redisHealthProbe = new RedisHealthProbe(template);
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
    void reportsHealthyRedisAndUnhealthyUnreachableKafka() {
        var redisCheck = new RedisDependencyHealthCheck(redisHealthProbe);
        var unreachableKafkaCheck = new KafkaDependencyHealthCheck("127.0.0.1:1");

        assertThat(redisCheck.isHealthy()).isTrue();
        assertThat(unreachableKafkaCheck.isHealthy()).isFalse();
    }
}
