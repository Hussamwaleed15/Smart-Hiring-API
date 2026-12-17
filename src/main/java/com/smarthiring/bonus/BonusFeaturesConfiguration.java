package com.smarthiring.bonus;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class BonusFeaturesConfiguration {

    /**
     * PostgreSQL-backed when a JdbcTemplate exists (interviews, status tokens and webhooks survive restarts).
     * {@code smart-hiring.webhooks.allowed-private-hosts} lists hosts that may resolve to private addresses (only for a
     * local test receiver, e.g. {@code host.docker.internal}); everything else must be public.
     */
    @Bean
    @ConditionalOnMissingBean(BonusFeaturesService.class)
    public BonusFeaturesService bonusFeaturesService(
            ObjectProvider<JdbcTemplate> jdbc,
            @Value("${smart-hiring.webhooks.allowed-private-hosts:}") String allowedPrivateHosts
    ) {
        Set<String> allowed = Arrays.stream(allowedPrivateHosts.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        JdbcTemplate template = jdbc.getIfAvailable();
        return new BonusFeaturesService(template, allowed, template != null);
    }

    @Bean
    @ConditionalOnProperty(name = "smart-hiring.webhooks.enabled", havingValue = "true")
    public WebhookDispatcher webhookDispatcher(BonusFeaturesService service, ObjectProvider<ObjectMapper> mapper) {
        return service.persistent() ? new WebhookDispatcher(service, mapper.getIfAvailable(ObjectMapper::new)) : null;
    }

    @Bean
    @ConditionalOnProperty(name = "smart-hiring.webhooks.enabled", havingValue = "true")
    public RedisMessageListenerContainer webhookPubSubContainer(ObjectProvider<RedisConnectionFactory> factory,
                                                                ObjectProvider<WebhookDispatcher> dispatcher) {
        RedisConnectionFactory connectionFactory = factory.getIfAvailable();
        WebhookDispatcher listener = dispatcher.getIfAvailable();
        if (connectionFactory == null || listener == null) {
            return null;
        }
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(listener, new PatternTopic("job:*:pub"));
        return container;
    }
}
