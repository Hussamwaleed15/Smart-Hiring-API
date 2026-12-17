package com.smarthiring.jobs;

import com.smarthiring.config.SmartHiringProperties;
import com.smarthiring.messaging.KafkaClientConfig;
import com.smarthiring.messaging.KafkaMessages;
import com.smarthiring.messaging.RescoreMessage;
import jakarta.annotation.PreDestroy;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

@Component
class KafkaRescoreEventPublisher implements RescoreEventPublisher {
    private final String bootstrapServers;
    /** First send after a restart includes connection + metadata fetch; 3 s was observed to be too short. */
    static final long SEND_TIMEOUT_SECONDS = 10;
    private volatile KafkaProducer<String, byte[]> producer;

    KafkaRescoreEventPublisher(SmartHiringProperties properties) {
        this.bootstrapServers = properties.kafka() != null ? properties.kafka().bootstrapServers() : "localhost:9092";
    }

    @Override
    public void publish(long jobId, int version) {
        try {
            KafkaProducer<String, byte[]> client = getOrCreateProducer();
            client.send(KafkaMessages.rescoreRecord(new RescoreMessage(jobId, (long) version)))
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new JobRequestException(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "kafka unavailable");
        }
    }

    /**
     * Same as the application publisher: connect and fetch rescore-topic metadata in the background once the
     * application is ready, so the first force-rescore after a restart is not answered with 503.
     */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    public void warmUp() {
        if (bootstrapServers == null || bootstrapServers.isBlank()) {
            return;
        }
        Thread warmer = new Thread(() -> {
            try {
                getOrCreateProducer().partitionsFor(com.smarthiring.messaging.Topics.RESCORE);
            } catch (RuntimeException ignored) {
                // Kafka not reachable yet; publish() retries on demand.
            }
        }, "kafka-rescore-producer-warmup");
        warmer.setDaemon(true);
        warmer.start();
    }

    private KafkaProducer<String, byte[]> getOrCreateProducer() {
        KafkaProducer<String, byte[]> current = producer;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (producer == null) {
                producer = new KafkaProducer<>(KafkaClientConfig.producer(bootstrapServers));
            }
            return producer;
        }
    }

    @PreDestroy
    void close() {
        KafkaProducer<String, byte[]> current = producer;
        if (current != null) {
            current.close(Duration.ofSeconds(2));
        }
    }
}
