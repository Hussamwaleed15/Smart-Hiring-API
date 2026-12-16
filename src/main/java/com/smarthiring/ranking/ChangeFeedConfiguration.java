package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.system.SystemMetricsRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ChangeFeedConfiguration {

    @Bean
    @ConditionalOnMissingBean(ChangeFeedRepository.class)
    public ChangeFeedRepository changeFeedRepository(
            StringRedisTemplate stringRedisTemplate,
            ObjectMapper objectMapper,
            ObjectProvider<SystemMetricsRegistry> metricsRegistryProvider
    ) {
        return new RedisChangeFeedRepository(
                stringRedisTemplate,
                objectMapper,
                metricsRegistryProvider.getIfAvailable()
        );
    }

    @Bean
    @ConditionalOnMissingBean(JobSseStreamHub.class)
    public JobSseStreamHub jobSseStreamHub(
            ChangeFeedRepository changeFeedRepository,
            ObjectMapper objectMapper,
            ObjectProvider<SystemMetricsRegistry> metricsRegistryProvider
    ) {
        return new JobSseStreamHub(
                changeFeedRepository,
                objectMapper,
                metricsRegistryProvider.getIfAvailable()
        );
    }

    @Bean
    @ConditionalOnProperty(name = "smart-hiring.sse.pubsub-enabled", havingValue = "true")
    @ConditionalOnMissingBean(name = "jobChangePubSubContainer")
    public RedisMessageListenerContainer jobChangePubSubContainer(
            RedisConnectionFactory connectionFactory,
            JobSseStreamHub streamHub
    ) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(
                new RedisJobChangePubSubListener(streamHub),
                new PatternTopic("job:*:pub")
        );
        return container;
    }
}
