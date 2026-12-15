package com.smarthiring.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "smart-hiring")
public record SmartHiringProperties(
        String role,
        ServicePorts ports,
        Database database,
        Kafka kafka,
        Redis redis,
        Authentication auth
) {
    public record ServicePorts(int api, int postgres, int kafka, int redis) {}
    public record Database(String host, int port, String name, String username, String password) {}
    public record Kafka(String bootstrapServers) {}
    public record Redis(
            String host,
            int port,
            String password,
            int database,
            Duration connectTimeout,
            Duration commandTimeout,
            Pool pool
    ) {
        public record Pool(int maxActive, int maxIdle, int minIdle, Duration maxWait) {}
    }
    public record Authentication(boolean enabled, String apiKey) {}
}
