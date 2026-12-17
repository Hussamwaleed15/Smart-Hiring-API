package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Spring wiring for the M5-T01 leaderboard repository and PostgreSQL rebuild service.
 */
@Configuration
public class RankingConfiguration {

    @Bean
    @ConditionalOnMissingBean(ObjectMapper.class)
    public ObjectMapper rankingObjectMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @Bean
    @ConditionalOnBean(StringRedisTemplate.class)
    @ConditionalOnMissingBean(LeaderboardRepository.class)
    public LeaderboardRepository leaderboardRepository(
            StringRedisTemplate stringRedisTemplate,
            ObjectMapper objectMapper
    ) {
        return new RedisLeaderboardRepository(stringRedisTemplate, objectMapper);
    }

    /**
     * Previously guarded by {@code @ConditionalOnBean({JdbcTemplate, LeaderboardRepository})}; on a regular
     * configuration that condition is evaluated before the auto-configured JdbcTemplate exists, so the bean was never
     * created. Dependencies are now resolved lazily.
     */
    @Bean
    @ConditionalOnMissingBean(LeaderboardRebuildService.class)
    public LeaderboardRebuildService leaderboardRebuildService(
            org.springframework.beans.factory.ObjectProvider<JdbcTemplate> jdbcTemplate,
            org.springframework.beans.factory.ObjectProvider<LeaderboardRepository> leaderboardRepository,
            ObjectMapper objectMapper
    ) {
        JdbcTemplate jdbc = jdbcTemplate.getIfAvailable();
        LeaderboardRepository repo = leaderboardRepository.getIfAvailable();
        if (jdbc == null || repo == null) {
            return null;
        }
        return new LeaderboardRebuildService(jdbc, repo, objectMapper);
    }
}
