package com.smarthiring.scoring;

import com.smarthiring.applications.ApplicationProfileResolutionService;
import com.smarthiring.config.SmartHiringProperties;
import com.smarthiring.persistence.ApplicationBatchWriter;
import com.smarthiring.ranking.LeaderboardRepository;
import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.system.SystemMetricsRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;

@Configuration
public class ScoringWorkerConfiguration {

    @Bean
    @ConditionalOnMissingBean(CandidateScoringEngine.class)
    public CandidateScoringEngine candidateScoringEngine() {
        return new CandidateScoringEngine();
    }

    @Bean
    @ConditionalOnBean(JdbcTemplate.class)
    @ConditionalOnMissingBean(JobScoringProfileLoader.class)
    public JobScoringProfileLoader jobScoringProfileLoader(JdbcTemplate jdbcTemplate) {
        return new JdbcJobScoringProfileLoader(jdbcTemplate);
    }

    @Bean
    @ConditionalOnBean({
            StringRedisTemplate.class,
            RedisKeySchema.class,
            LeaderboardRepository.class,
            ApplicationBatchWriter.class,
            SystemMetricsRegistry.class,
            Clock.class
    })
    @ConditionalOnMissingBean(ScoringResultSink.class)
    public ScoringResultSink scoringResultSink(
            StringRedisTemplate stringRedisTemplate,
            RedisKeySchema redisKeySchema,
            LeaderboardRepository leaderboardRepository,
            ApplicationBatchWriter applicationBatchWriter,
            SystemMetricsRegistry systemMetricsRegistry,
            Clock systemClock
    ) {
        return new CompositeScoringResultSink(
                stringRedisTemplate,
                redisKeySchema,
                leaderboardRepository,
                applicationBatchWriter,
                systemMetricsRegistry,
                systemClock
        );
    }

    @Bean
    @ConditionalOnBean({
            JobScoringProfileLoader.class,
            ApplicationProfileResolutionService.class,
            CandidateScoringEngine.class,
            ScoringResultSink.class
    })
    @ConditionalOnMissingBean(ApplicationScoringProcessor.class)
    public ApplicationScoringProcessor applicationScoringProcessor(
            JobScoringProfileLoader jobScoringProfileLoader,
            ApplicationProfileResolutionService applicationProfileResolutionService,
            CandidateScoringEngine candidateScoringEngine,
            ScoringResultSink scoringResultSink
    ) {
        return new ApplicationScoringProcessor(
                jobScoringProfileLoader,
                applicationProfileResolutionService,
                candidateScoringEngine,
                scoringResultSink
        );
    }

    @Bean
    @ConditionalOnBean({SmartHiringProperties.class, ApplicationScoringProcessor.class})
    @ConditionalOnMissingBean(KafkaScoringWorker.class)
    public KafkaScoringWorker kafkaScoringWorker(
            SmartHiringProperties properties,
            ApplicationScoringProcessor applicationScoringProcessor
    ) {
        String role = properties.role() == null ? "" : properties.role().trim().toLowerCase();
        boolean autoStart = "worker".equals(role) || "all".equals(role);
        String bootstrapServers = properties.kafka() != null && properties.kafka().bootstrapServers() != null
                ? properties.kafka().bootstrapServers()
                : "";
        return new KafkaScoringWorker(bootstrapServers, autoStart, applicationScoringProcessor);
    }
}
