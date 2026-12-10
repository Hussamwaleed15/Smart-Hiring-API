package com.smarthiring.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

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
    public record Redis(String host, int port) {}
    public record Authentication(boolean enabled, String apiKey) {}
}
