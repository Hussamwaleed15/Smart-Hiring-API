package com.smarthiring.scoring;

import com.smarthiring.applications.ApplicationEventPublisher;
import com.smarthiring.config.SmartHiringProperties;
import com.smarthiring.jobs.RescoreEventPublisher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class RescoreCoordinatorConfiguration {

    @Bean
    @ConditionalOnMissingBean(RescoreApplicationSource.class)
    public RescoreApplicationSource rescoreApplicationSource(JdbcTemplate jdbcTemplate) {
        return new JdbcRescoreApplicationSource(jdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean(RescoreCoordinatorService.class)
    public RescoreCoordinatorService rescoreCoordinatorService(
            RescoreApplicationSource rescoreApplicationSource,
            ApplicationEventPublisher applicationEventPublisher,
            RescoreEventPublisher rescoreEventPublisher
    ) {
        return new RescoreCoordinatorService(
                rescoreApplicationSource,
                applicationEventPublisher,
                rescoreEventPublisher
        );
    }

    @Bean
    @ConditionalOnMissingBean(KafkaRescoreCoordinatorWorker.class)
    public KafkaRescoreCoordinatorWorker kafkaRescoreCoordinatorWorker(
            SmartHiringProperties properties,
            RescoreCoordinatorService rescoreCoordinatorService
    ) {
        String role = properties.role() == null ? "" : properties.role().trim().toLowerCase();
        boolean autoStart = "worker".equals(role) || "all".equals(role);
        String bootstrapServers = properties.kafka() != null && properties.kafka().bootstrapServers() != null
                ? properties.kafka().bootstrapServers()
                : "";
        return new KafkaRescoreCoordinatorWorker(bootstrapServers, autoStart, rescoreCoordinatorService);
    }
}
