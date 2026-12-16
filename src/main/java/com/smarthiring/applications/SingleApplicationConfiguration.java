package com.smarthiring.applications;

import com.smarthiring.system.SystemMetricsRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class SingleApplicationConfiguration {

    @Bean
    public SingleApplicationService singleApplicationService(
            ApplicationJsonCodec applicationJsonCodec,
            ApplicationJobGuard applicationJobGuard,
            ApplicationDeduplicationStore applicationDeduplicationStore,
            ApplicationEventPublisher applicationEventPublisher,
            SystemMetricsRegistry systemMetricsRegistry,
            Clock systemClock
    ) {
        return new SingleApplicationService(
                applicationJsonCodec,
                applicationJobGuard,
                applicationDeduplicationStore,
                applicationEventPublisher,
                systemMetricsRegistry,
                systemClock
        );
    }
}
