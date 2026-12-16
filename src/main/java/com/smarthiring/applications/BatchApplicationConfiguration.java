package com.smarthiring.applications;

import com.smarthiring.system.SystemMetricsRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class BatchApplicationConfiguration {

    @Bean
    public BatchApplicationService batchApplicationService(
            ApplicationJsonCodec applicationJsonCodec,
            ApplicationJobGuard applicationJobGuard,
            ApplicationDeduplicationStore applicationDeduplicationStore,
            ApplicationEventPublisher applicationEventPublisher,
            SystemMetricsRegistry systemMetricsRegistry,
            Clock systemClock
    ) {
        return new BatchApplicationService(
                applicationJsonCodec,
                applicationJobGuard,
                applicationDeduplicationStore,
                applicationEventPublisher,
                systemMetricsRegistry,
                systemClock
        );
    }
}
