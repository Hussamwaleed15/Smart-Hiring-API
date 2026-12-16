package com.smarthiring.applications;

import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.system.SystemMetricsRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;

@Configuration
public class UploadApplicationConfiguration {

    @Bean
    public CvTextExtractor cvTextExtractor() {
        return new CvTextExtractor();
    }

    @Bean
    public UploadApplicationService uploadApplicationService(
            CvTextExtractor cvTextExtractor,
            SingleApplicationService singleApplicationService,
            ApplicationJobGuard applicationJobGuard,
            ApplicationDeduplicationStore applicationDeduplicationStore,
            StringRedisTemplate stringRedisTemplate,
            RedisKeySchema redisKeySchema,
            SystemMetricsRegistry systemMetricsRegistry,
            Clock systemClock
    ) {
        return new UploadApplicationService(
                cvTextExtractor,
                singleApplicationService,
                applicationJobGuard,
                applicationDeduplicationStore,
                stringRedisTemplate,
                redisKeySchema,
                systemMetricsRegistry,
                systemClock
        );
    }
}
