package com.smarthiring.applications;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.ranking.LeaderboardRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ApplicationQueryConfiguration {

    @Bean
    @ConditionalOnMissingBean(ApplicationQueryRepository.class)
    public ApplicationQueryRepository applicationQueryRepository(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper
    ) {
        return new JdbcApplicationQueryRepository(jdbcTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean(RedisApplicationStubReader.class)
    public RedisApplicationStubReader redisApplicationStubReader(
            ObjectProvider<StringRedisTemplate> stringRedisTemplateProvider,
            ObjectMapper objectMapper
    ) {
        StringRedisTemplate redisTemplate = stringRedisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return null;
        }
        return new RedisApplicationStubReader(redisTemplate, objectMapper);
    }

    @Bean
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
