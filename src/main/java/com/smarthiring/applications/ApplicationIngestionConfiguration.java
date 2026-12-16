package com.smarthiring.applications;

import com.smarthiring.config.SmartHiringProperties;
import com.smarthiring.redis.RedisKeySchema;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;

@Configuration
public class ApplicationIngestionConfiguration {

    @Bean
    public ApplicationJsonCodec applicationJsonCodec() {
        return new ApplicationJsonCodec();
    }

    @Bean
    public ApplicationJobGuard applicationJobGuard(
            StringRedisTemplate stringRedisTemplate,
            RedisKeySchema redisKeySchema,
            ObjectProvider<JdbcTemplate> jdbcTemplateProvider,
            Clock systemClock
    ) {
        return new RedisBackedApplicationJobGuard(
                stringRedisTemplate,
                redisKeySchema,
                jdbcTemplateProvider,
                systemClock
        );
    }

    @Bean
    public ApplicationDeduplicationStore applicationDeduplicationStore(
            StringRedisTemplate stringRedisTemplate,
            RedisKeySchema redisKeySchema,
            ApplicationJsonCodec applicationJsonCodec
    ) {
        return new RedisApplicationDeduplicationStore(
                stringRedisTemplate,
                redisKeySchema,
                applicationJsonCodec
        );
    }

    @Bean
    public ApplicationEventPublisher applicationEventPublisher(SmartHiringProperties properties) {
        String bootstrapServers = properties.kafka() != null && properties.kafka().bootstrapServers() != null
                ? properties.kafka().bootstrapServers()
                : "";
        return new KafkaApplicationEventPublisher(bootstrapServers);
    }
}
