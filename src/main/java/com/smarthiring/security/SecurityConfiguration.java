package com.smarthiring.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.config.SmartHiringProperties;
import com.smarthiring.redis.RedisKeySchema;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class SecurityConfiguration {

    @Bean
    public ApiKeyAuthenticator apiKeyAuthenticator(SmartHiringProperties properties) {
        SmartHiringProperties.Authentication auth = properties.auth();
        boolean enabled = auth != null && auth.enabled();
        String apiKey = auth != null ? auth.apiKey() : null;
        return new ApiKeyAuthenticator(enabled, apiKey);
    }

    @Bean
    public ClientIpResolver clientIpResolver() {
        return new ClientIpResolver();
    }

    @Bean
    public RateLimiter rateLimiter(
            StringRedisTemplate stringRedisTemplate,
            RedisKeySchema redisKeySchema,
            RateLimitProperties rateLimitProperties
    ) {
        return new RedisRateLimiter(
                stringRedisTemplate,
                redisKeySchema,
                rateLimitProperties.resolvedRequestsPerSecond(),
                rateLimitProperties.resolvedWindowSeconds()
        );
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public ApiKeyAuthenticationFilter apiKeyAuthenticationFilter(
            ApiKeyAuthenticator authenticator,
            ClientIpResolver clientIpResolver,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        return new ApiKeyAuthenticationFilter(
                authenticator,
                clientIpResolver,
                objectMapperProvider.getIfAvailable(ObjectMapper::new)
        );
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    public RateLimitFilter rateLimitFilter(
            RateLimitProperties rateLimitProperties,
            RateLimiter rateLimiter,
            ClientIpResolver clientIpResolver,
            ObjectProvider<ObjectMapper> objectMapperProvider
    ) {
        return new RateLimitFilter(
                rateLimitProperties.isEnabled(),
                rateLimiter,
                clientIpResolver,
                objectMapperProvider.getIfAvailable(ObjectMapper::new)
        );
    }
}
