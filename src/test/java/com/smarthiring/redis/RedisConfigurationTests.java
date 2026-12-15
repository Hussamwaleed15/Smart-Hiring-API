package com.smarthiring.redis;

import com.smarthiring.SmartHiringApplication;
import com.smarthiring.config.SmartHiringProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisConfigurationTests {

    @Test
    void defaultRedisConfigurationLoadsOfflineWithoutExternalServer() {
        try (var context = new SpringApplicationBuilder(SmartHiringApplication.class)
                .web(WebApplicationType.NONE)
                .run()) {
            SmartHiringProperties.Redis redis = context.getBean(SmartHiringProperties.class).redis();
            assertThat(redis.host()).isEqualTo("localhost");
            assertThat(redis.port()).isEqualTo(6379);
            assertThat(redis.database()).isEqualTo(0);
            assertThat(redis.connectTimeout()).isEqualTo(Duration.ofSeconds(2));
            assertThat(redis.commandTimeout()).isEqualTo(Duration.ofSeconds(1));
            assertThat(redis.pool().maxActive()).isEqualTo(16);
            assertThat(redis.pool().maxIdle()).isEqualTo(8);
            assertThat(redis.pool().minIdle()).isEqualTo(2);
            assertThat(redis.pool().maxWait()).isEqualTo(Duration.ofMillis(500));

            assertThat(context.getBean(LettuceConnectionFactory.class)).isNotNull();
            assertThat(context.getBean(StringRedisTemplate.class)).isNotNull();
            assertThat(context.getBean(RedisKeySchema.class)).isNotNull();
            assertThat(context.getBean(RedisHealthProbe.class)).isNotNull();
            assertThat(context.getBean(RedisRebuildHook.class)).isNotNull();
        }
    }

    @Test
    void environmentVariablesOverrideRedisAuthTimeoutsAndPool() {
        var environment = new StandardEnvironment();
        var name = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
        environment.getPropertySources().replace(name, new SystemEnvironmentPropertySource(name, Map.of(
                "REDIS_HOST", "redis",
                "REDIS_PORT", "6380",
                "REDIS_PASSWORD", "test-secret",
                "REDIS_DATABASE", "2",
                "REDIS_CONNECT_TIMEOUT", "3s",
                "REDIS_COMMAND_TIMEOUT", "750ms",
                "REDIS_POOL_MAX_ACTIVE", "32",
                "REDIS_POOL_MAX_WAIT", "250ms"
        )));

        try (var context = new SpringApplicationBuilder(SmartHiringApplication.class)
                .environment(environment)
                .web(WebApplicationType.NONE)
                .run()) {
            SmartHiringProperties.Redis redis = context.getBean(SmartHiringProperties.class).redis();
            assertThat(redis.host()).isEqualTo("redis");
            assertThat(redis.port()).isEqualTo(6380);
            assertThat(redis.password()).isEqualTo("test-secret");
            assertThat(redis.database()).isEqualTo(2);
            assertThat(redis.connectTimeout()).isEqualTo(Duration.ofSeconds(3));
            assertThat(redis.commandTimeout()).isEqualTo(Duration.ofMillis(750));
            assertThat(redis.pool().maxActive()).isEqualTo(32);
            assertThat(redis.pool().maxWait()).isEqualTo(Duration.ofMillis(250));
        }
    }

    @Test
    void invalidRedisPoolOrTimeoutConfigurationIsRejected() {
        var badPool = new SmartHiringProperties.Redis(
                "localhost", 6379, "pw", 0,
                Duration.ofSeconds(2), Duration.ofSeconds(1),
                new SmartHiringProperties.Redis.Pool(0, 0, 0, Duration.ofMillis(100)));

        assertThatThrownBy(() -> RedisInfrastructureConfiguration.createConnectionFactory(badPool))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("maxActive");

        var badTimeout = new SmartHiringProperties.Redis(
                "localhost", 6379, "pw", 0,
                Duration.ZERO, Duration.ofSeconds(1),
                new SmartHiringProperties.Redis.Pool(4, 2, 0, Duration.ofMillis(100)));

        assertThatThrownBy(() -> RedisInfrastructureConfiguration.createConnectionFactory(badTimeout))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("connectTimeout");
    }
}
