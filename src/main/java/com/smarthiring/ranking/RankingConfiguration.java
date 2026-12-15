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

    @Bean
    @ConditionalOnBean({JdbcTemplate.class, LeaderboardRepository.class})
    @ConditionalOnMissingBean(LeaderboardRebuildService.class)
    public LeaderboardRebuildService leaderboardRebuildService(
            JdbcTemplate jdbcTemplate,
            LeaderboardRepository leaderboardRepository,
            ObjectMapper objectMapper
    ) {
        return new LeaderboardRebuildService(jdbcTemplate, leaderboardRepository, objectMapper);
    }
}
