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
    private volatile KafkaProducer<String, byte[]> producer;

    KafkaRescoreEventPublisher(SmartHiringProperties properties) {
        this.bootstrapServers = properties.kafka() != null ? properties.kafka().bootstrapServers() : "localhost:9092";
    }

    @Override
    public void publish(long jobId, int version) {
        try {
            KafkaProducer<String, byte[]> client = getOrCreateProducer();
            client.send(KafkaMessages.rescoreRecord(new RescoreMessage(jobId, (long) version)))
                    .get(3, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new JobRequestException(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "kafka unavailable");
        }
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
