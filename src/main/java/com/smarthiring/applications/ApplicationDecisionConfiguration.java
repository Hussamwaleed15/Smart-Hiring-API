package com.smarthiring.applications;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ApplicationDecisionConfiguration {

    @Bean
    @ConditionalOnMissingBean(ApplicationDecisionRepository.class)
    public ApplicationDecisionRepository applicationDecisionRepository(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper
    ) {
        return new JdbcApplicationDecisionRepository(jdbcTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean(DecisionChangePublisher.class)
    public DecisionChangePublisher decisionChangePublisher(
            ObjectProvider<StringRedisTemplate> stringRedisTemplateProvider,
            ObjectMapper objectMapper
    ) {
        StringRedisTemplate redisTemplate = stringRedisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return (jobId, applicationId, decision, seq, timestamp) -> {};
        }
        return new RedisDecisionChangePublisher(redisTemplate, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean(ApplicationDecisionService.class)
    public ApplicationDecisionService applicationDecisionService(
            ApplicationDecisionRepository repository,
            ObjectProvider<DecisionChangePublisher> changePublisherProvider,
            ObjectProvider<Clock> clockProvider
    ) {
        return new ApplicationDecisionService(
                repository,
                changePublisherProvider.getIfAvailable(),
                clockProvider.getIfAvailable(Clock::systemUTC)
        );
    }
}
