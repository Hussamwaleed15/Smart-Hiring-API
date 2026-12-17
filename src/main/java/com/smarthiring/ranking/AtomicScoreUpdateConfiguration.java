package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration
public class AtomicScoreUpdateConfiguration {

    /**
     * Wires the atomic Lua score updater (version guard, counters, APPLICATION_SCORED and TOP_CHANGED events).
     *
     * <p>Previously guarded by {@code @ConditionalOnBean(StringRedisTemplate.class)} on a regular
     * {@code @Configuration}. Such conditions are evaluated before other configurations register their beans, so
     * the condition was false at runtime, this bean never existed, and scoring silently used the non-atomic
     * fallback without the stale-version guard or change events. The template is now resolved lazily instead.
     */
    @Bean
    @ConditionalOnMissingBean(AtomicScoreUpdater.class)
    public AtomicScoreUpdater atomicScoreUpdater(
            ObjectProvider<StringRedisTemplate> stringRedisTemplate,
            ObjectProvider<ObjectMapper> objectMapper
    ) {
        StringRedisTemplate template = stringRedisTemplate.getIfAvailable();
        if (template == null) {
            return null; // no Redis in this context (e.g. web slice tests): callers fall back
        }
        return new RedisAtomicScoreUpdater(template, objectMapper.getIfAvailable(ObjectMapper::new));
    }
}
