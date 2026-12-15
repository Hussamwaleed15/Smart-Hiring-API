package com.smarthiring.redis;

import com.smarthiring.config.SmartHiringProperties;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.api.StatefulConnection;
import org.apache.commons.pool2.impl.GenericObjectPoolConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettucePoolingClientConfiguration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Configures pooled Lettuce connectivity for Redis 7.4 from {@link SmartHiringProperties.Redis}.
 *
 * <p>Connections are opened lazily on first command so the application context can load
 * without a running Redis server during offline unit tests.
 */
@Configuration
public class RedisInfrastructureConfiguration {

    @Bean
    public RedisKeySchema redisKeySchema() {
        return RedisKeySchema.DEFAULT;
    }

    @Bean
    public LettuceConnectionFactory redisConnectionFactory(SmartHiringProperties properties) {
        return createConnectionFactory(properties.redis());
    }

    @Bean
    public StringRedisTemplate stringRedisTemplate(LettuceConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    @Bean
    public RedisHealthProbe redisHealthProbe(StringRedisTemplate stringRedisTemplate) {
        return new RedisHealthProbe(stringRedisTemplate);
    }

    @Bean
    public RedisRebuildHook redisRebuildHook(StringRedisTemplate stringRedisTemplate) {
        return new RedisRebuildHook(stringRedisTemplate);
    }

    /**
     * Reusable factory method so integration tests can construct isolated pooled factories
     * (e.g., with small pool sizes or custom credentials) using the exact production wiring.
     */
    public static LettuceConnectionFactory createConnectionFactory(SmartHiringProperties.Redis redis) {
        validateConfig(redis);

        RedisStandaloneConfiguration standalone = new RedisStandaloneConfiguration(redis.host(), redis.port());
        standalone.setDatabase(redis.database());
        if (redis.password() != null && !redis.password().isEmpty()) {
            standalone.setPassword(RedisPassword.of(redis.password()));
        }

        GenericObjectPoolConfig<StatefulConnection<?, ?>> poolConfig = new GenericObjectPoolConfig<>();
        poolConfig.setMaxTotal(redis.pool().maxActive());
        poolConfig.setMaxIdle(redis.pool().maxIdle());
        poolConfig.setMinIdle(redis.pool().minIdle());
        poolConfig.setMaxWait(redis.pool().maxWait());
        poolConfig.setBlockWhenExhausted(true);

        SocketOptions socketOptions = SocketOptions.builder()
                .connectTimeout(redis.connectTimeout())
                .build();
        ClientOptions clientOptions = ClientOptions.builder()
                .socketOptions(socketOptions)
                .build();

        LettucePoolingClientConfiguration clientConfig = LettucePoolingClientConfiguration.builder()
                .poolConfig(poolConfig)
                .clientOptions(clientOptions)
                .commandTimeout(redis.commandTimeout())
                .build();

        LettuceConnectionFactory factory = new LettuceConnectionFactory(standalone, clientConfig);
        // Disable shared native connection so every operation genuinely borrows from commons-pool2.
        factory.setShareNativeConnection(false);
        return factory;
    }

    private static void validateConfig(SmartHiringProperties.Redis redis) {
        if (redis == null) {
            throw new IllegalArgumentException("Redis configuration must not be null");
        }
        if (redis.host() == null || redis.host().isBlank()) {
            throw new IllegalArgumentException("Redis host must not be blank");
        }
        if (redis.port() <= 0 || redis.port() > 65535) {
            throw new IllegalArgumentException("Redis port out of range: " + redis.port());
        }
        if (redis.database() < 0) {
            throw new IllegalArgumentException("Redis database index must be >= 0");
        }
        if (redis.connectTimeout() == null || redis.connectTimeout().isNegative() || redis.connectTimeout().isZero()) {
            throw new IllegalArgumentException("Redis connectTimeout must be positive");
        }
        if (redis.commandTimeout() == null || redis.commandTimeout().isNegative() || redis.commandTimeout().isZero()) {
            throw new IllegalArgumentException("Redis commandTimeout must be positive");
        }
        if (redis.pool() == null || redis.pool().maxActive() <= 0) {
            throw new IllegalArgumentException("Redis pool.maxActive must be positive");
        }
        if (redis.pool().maxWait() == null || redis.pool().maxWait().isNegative()) {
            throw new IllegalArgumentException("Redis pool.maxWait must be non-negative");
        }
    }
}
