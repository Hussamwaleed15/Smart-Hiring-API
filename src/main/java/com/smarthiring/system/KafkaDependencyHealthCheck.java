package com.smarthiring.system;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;

import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class KafkaDependencyHealthCheck implements DependencyHealthCheck {
    private final String bootstrapServers;

    public KafkaDependencyHealthCheck(String bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    @Override
    public String name() {
        return "kafka";
    }

    @Override
    public boolean isHealthy() {
        if (bootstrapServers == null || bootstrapServers.isBlank()) {
            return false;
        }
        Map<String, Object> config = Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                AdminClientConfig.REQUEST_TIMEOUT_MS_CONFIG, 1500,
                AdminClientConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 2000,
                AdminClientConfig.RETRIES_CONFIG, 0
        );
        try (AdminClient adminClient = AdminClient.create(config)) {
            String clusterId = adminClient.describeCluster().clusterId().get(2, TimeUnit.SECONDS);
            return clusterId != null && !clusterId.isBlank();
        } catch (Exception ex) {
            return false;
        }
    }
}
