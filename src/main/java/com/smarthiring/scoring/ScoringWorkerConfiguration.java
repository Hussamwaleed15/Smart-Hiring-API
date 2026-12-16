package com.smarthiring.scoring;

import com.smarthiring.applications.ApplicationProfileResolutionService;
import com.smarthiring.config.SmartHiringProperties;
import com.smarthiring.persistence.ApplicationBatchWriter;
import com.smarthiring.ranking.AtomicScoreUpdater;
import com.smarthiring.ranking.LeaderboardRepository;
import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.system.SystemMetricsRegistry;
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
public class ScoringWorkerConfiguration {

    @Bean
    @ConditionalOnMissingBean(CandidateScoringEngine.class)
    public CandidateScoringEngine candidateScoringEngine() {
        return new CandidateScoringEngine();
    }

    @Bean
    @ConditionalOnMissingBean(JobScoringProfileLoader.class)
    public JobScoringProfileLoader jobScoringProfileLoader(JdbcTemplate jdbcTemplate) {
        return new JdbcJobScoringProfileLoader(jdbcTemplate);
    }

    @Bean
    @ConditionalOnMissingBean(ScoringResultSink.class)
    public ScoringResultSink scoringResultSink(
            StringRedisTemplate stringRedisTemplate,
            RedisKeySchema redisKeySchema,
            LeaderboardRepository leaderboardRepository,
            ObjectProvider<AtomicScoreUpdater> atomicScoreUpdaterProvider,
            ApplicationBatchWriter applicationBatchWriter,
            SystemMetricsRegistry systemMetricsRegistry,
            Clock systemClock
    ) {
        return new CompositeScoringResultSink(
                stringRedisTemplate,
                redisKeySchema,
                leaderboardRepository,
                atomicScoreUpdaterProvider.getIfAvailable(),
                applicationBatchWriter,
                systemMetricsRegistry,
                systemClock
        );
    }

    @Bean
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
