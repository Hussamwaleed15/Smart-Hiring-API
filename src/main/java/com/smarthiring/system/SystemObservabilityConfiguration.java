package com.smarthiring.system;

import com.smarthiring.config.SmartHiringProperties;
import com.smarthiring.redis.RedisHealthProbe;
import com.smarthiring.redis.RedisKeySchema;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import javax.sql.DataSource;
import java.time.Clock;
import java.util.List;

@Configuration
public class SystemObservabilityConfiguration {

    @Bean
    public Clock systemClock() {
        return Clock.systemUTC();
    }

    @Bean
    public SystemMetricsRegistry systemMetricsRegistry(Clock systemClock) {
        return new SystemMetricsRegistry(systemClock);
    }

    @Bean
    public DependencyHealthCheck postgresDependencyHealthCheck(ObjectProvider<DataSource> dataSourceProvider) {
        return new PostgresDependencyHealthCheck(dataSourceProvider);
    }

    @Bean
    public DependencyHealthCheck redisDependencyHealthCheck(RedisHealthProbe redisHealthProbe) {
        return new RedisDependencyHealthCheck(redisHealthProbe);
    }

    @Bean
    public DependencyHealthCheck kafkaDependencyHealthCheck(SmartHiringProperties properties) {
        String bootstrapServers = properties.kafka() != null ? properties.kafka().bootstrapServers() : "";
        return new KafkaDependencyHealthCheck(bootstrapServers);
    }

    @Bean
    public SystemHealthService systemHealthService(List<DependencyHealthCheck> checks, Clock systemClock) {
        return new SystemHealthService(checks, systemClock);
    }

    @Bean
    public SystemStatsService systemStatsService(
            SystemMetricsRegistry metricsRegistry,
            StringRedisTemplate stringRedisTemplate,
            RedisKeySchema redisKeySchema
    ) {
        return new SystemStatsService(metricsRegistry, stringRedisTemplate, redisKeySchema);
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public RequestMetricsFilter requestMetricsFilter(SystemMetricsRegistry metricsRegistry) {
        return new RequestMetricsFilter(metricsRegistry);
    }
}
