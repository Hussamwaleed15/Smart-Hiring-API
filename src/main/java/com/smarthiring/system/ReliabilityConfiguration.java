package com.smarthiring.system;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.persistence.ApplicationBatchWriter;
import com.smarthiring.persistence.FailedApplicationRecorder;
import com.smarthiring.ranking.JobChangeEmitter;
import com.smarthiring.ranking.LeaderboardRebuildService;
import com.smarthiring.ranking.RedisRecoveryService;
import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.security.StreamTokenService;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Beans added by the reliability work. Every dependency is resolved lazily through {@link ObjectProvider} (never
 * {@code @ConditionalOnBean} on a regular configuration, which is evaluated too early); a bean whose dependencies are
 * missing in a given context (e.g. web slice tests) is simply not available and callers skip it.
 */
@Configuration
public class ReliabilityConfiguration {

    private static RedisKeySchema schema(ObjectProvider<RedisKeySchema> keys) {
        return keys.getIfAvailable(() -> RedisKeySchema.DEFAULT);
    }

    @Bean
    public StreamTokenService streamTokenService(ObjectProvider<StringRedisTemplate> redis) {
        StringRedisTemplate template = redis.getIfAvailable();
        return template == null ? null : new StreamTokenService(template);
    }

    @Bean
    public JobChangeEmitter jobChangeEmitter(ObjectProvider<StringRedisTemplate> redis,
                                             ObjectProvider<JdbcTemplate> jdbc,
                                             ObjectProvider<RedisKeySchema> keys,
                                             ObjectProvider<ObjectMapper> mapper,
                                             ObjectProvider<Clock> clock) {
        StringRedisTemplate template = redis.getIfAvailable();
        JdbcTemplate jdbcTemplate = jdbc.getIfAvailable();
        if (template == null || jdbcTemplate == null) {
            return null;
        }
        return new JobChangeEmitter(template, jdbcTemplate, schema(keys), mapper.getIfAvailable(ObjectMapper::new),
                clock.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    public FailedApplicationRecorder failedApplicationRecorder(ObjectProvider<StringRedisTemplate> redis,
                                                               ObjectProvider<RedisKeySchema> keys,
                                                               ObjectProvider<ApplicationBatchWriter> writer,
                                                               ObjectProvider<Clock> clock) {
        StringRedisTemplate template = redis.getIfAvailable();
        ApplicationBatchWriter batchWriter = writer.getIfAvailable();
        if (template == null || batchWriter == null) {
            return null;
        }
        return new FailedApplicationRecorder(template, schema(keys), batchWriter, clock.getIfAvailable(Clock::systemUTC));
    }

    @Bean
    public RedisRecoveryService redisRecoveryService(ObjectProvider<JdbcTemplate> jdbc,
                                                     ObjectProvider<StringRedisTemplate> redis,
                                                     ObjectProvider<RedisKeySchema> keys,
                                                     ObjectProvider<LeaderboardRebuildService> rebuild,
                                                     ObjectProvider<ObjectMapper> mapper) {
        JdbcTemplate jdbcTemplate = jdbc.getIfAvailable();
        StringRedisTemplate template = redis.getIfAvailable();
        LeaderboardRebuildService rebuildService = rebuild.getIfAvailable();
        if (jdbcTemplate == null || template == null || rebuildService == null) {
            return null;
        }
        return new RedisRecoveryService(jdbcTemplate, template, schema(keys), rebuildService,
                mapper.getIfAvailable(ObjectMapper::new));
    }
}
