package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.system.SystemMetricsRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class JobAnalyticsConfiguration {

    @Bean
    @ConditionalOnMissingBean(LeaderboardRepository.class)
    public LeaderboardRepository leaderboardRepository(
            StringRedisTemplate stringRedisTemplate,
            ObjectMapper objectMapper
    ) {
        return new RedisLeaderboardRepository(stringRedisTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean(JobAnalyticsRepository.class)
    public JobAnalyticsRepository jobAnalyticsRepository(
            JdbcTemplate jdbcTemplate,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            ObjectProvider<SystemMetricsRegistry> metricsRegistryProvider
    ) {
        return new RedisPostgresJobAnalyticsRepository(
                jdbcTemplate,
                redisTemplateProvider.getIfAvailable(),
                objectMapper,
                metricsRegistryProvider.getIfAvailable()
        );
    }
}
