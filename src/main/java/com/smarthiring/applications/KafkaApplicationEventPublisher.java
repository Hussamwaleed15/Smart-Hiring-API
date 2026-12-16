package com.smarthiring.applications;

import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.messaging.KafkaClientConfig;
import com.smarthiring.messaging.KafkaMessages;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.DisposableBean;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

public class KafkaApplicationEventPublisher implements ApplicationEventPublisher, DisposableBean {
    private static final Duration DEFAULT_SEND_TIMEOUT = Duration.ofSeconds(5);

    private final String bootstrapServers;
    private final Duration sendTimeout;
    private volatile Producer<String, byte[]> producer;

    public KafkaApplicationEventPublisher(String bootstrapServers) {
        this(bootstrapServers, DEFAULT_SEND_TIMEOUT);
    }

    public KafkaApplicationEventPublisher(String bootstrapServers, Duration sendTimeout) {
        this.bootstrapServers = Objects.requireNonNull(bootstrapServers, "bootstrapServers must not be null");
        this.sendTimeout = Objects.requireNonNull(sendTimeout, "sendTimeout must not be null");
    }

    KafkaApplicationEventPublisher(Producer<String, byte[]> producer, Duration sendTimeout) {
        this.bootstrapServers = "";
        this.producer = Objects.requireNonNull(producer, "producer must not be null");
        this.sendTimeout = Objects.requireNonNull(sendTimeout, "sendTimeout must not be null");
    }

    @Override
    public void publish(ApplicationMessage message) {
        Objects.requireNonNull(message, "message must not be null");
        ProducerRecord<String, byte[]> record = KafkaMessages.applicationRecord(message);
        try {
            getOrCreateProducer().send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNAVAILABLE,
                    "kafka publish interrupted",
                    exception
            );
        } catch (Exception exception) {
            throw new ApplicationContractException(
                    ApplicationErrorCode.UNAVAILABLE,
                    "kafka unavailable",
                    exception
            );
        }
    }

    private Producer<String, byte[]> getOrCreateProducer() {
        Producer<String, byte[]> current = producer;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (producer == null) {
                if (bootstrapServers.isBlank()) {
                    throw new ApplicationContractException(
                            ApplicationErrorCode.UNAVAILABLE,
                            "kafka bootstrap servers not configured"
                    );
                }
                producer = new KafkaProducer<>(KafkaClientConfig.producer(bootstrapServers));
            }
            return producer;
        }
    }

    @Override
    public void destroy() {
        Producer<String, byte[]> current = producer;
        if (current != null) {
            current.close(Duration.ofSeconds(2));
        }
    }
}
