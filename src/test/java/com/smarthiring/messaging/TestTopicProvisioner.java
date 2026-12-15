package com.smarthiring.messaging;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.errors.TopicExistsException;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/** Creates the topics of {@code kafka/topics.csv} on a test broker, like {@code docker/kafka-init.sh} does. */
final class TestTopicProvisioner {
    private TestTopicProvisioner() {
    }

    /** Safe to call twice: topics that exist are left alone. */
    static void provision(String bootstrapServers) throws Exception {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers))) {
            List<NewTopic> topics = TopicCatalog.load().stream()
                    .map(spec -> new NewTopic(spec.name(), spec.partitions(), (short) spec.replicationFactor())
                            .configs(Map.of(
                                    "retention.ms", Long.toString(spec.retentionMs()),
                                    "max.message.bytes", Integer.toString(spec.maxMessageBytes()))))
                    .toList();
            for (var result : admin.createTopics(topics).values().entrySet()) {
                try {
                    result.getValue().get();
                } catch (ExecutionException exception) {
                    if (!(exception.getCause() instanceof TopicExistsException)) {
                        throw exception;
                    }
                }
            }
        }
    }
}
