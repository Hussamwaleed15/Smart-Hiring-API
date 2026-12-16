package com.smarthiring.applications;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.ranking.LeaderboardRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class ApplicationQueryConfiguration {

    @Bean
    @ConditionalOnBean(JdbcTemplate.class)
    @ConditionalOnMissingBean(ApplicationQueryRepository.class)
    public ApplicationQueryRepository applicationQueryRepository(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper
    ) {
        return new JdbcApplicationQueryRepository(jdbcTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnBean(StringRedisTemplate.class)
    @ConditionalOnMissingBean(RedisApplicationStubReader.class)
    public RedisApplicationStubReader redisApplicationStubReader(
            StringRedisTemplate stringRedisTemplate,
            ObjectMapper objectMapper
    ) {
        return new RedisApplicationStubReader(stringRedisTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnBean(ApplicationQueryRepository.class)
    @ConditionalOnMissingBean(ApplicationQueryService.class)
    public ApplicationQueryService applicationQueryService(
            ApplicationQueryRepository queryRepository,
            ObjectProvider<LeaderboardRepository> leaderboardRepositoryProvider,
            ObjectProvider<RedisApplicationStubReader> stubReaderProvider
    ) {
        return new ApplicationQueryService(
                queryRepository,
                leaderboardRepositoryProvider.getIfAvailable(),
                stubReaderProvider.getIfAvailable()
        );
    }
}
