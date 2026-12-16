package com.smarthiring.scoring;

import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.messaging.KafkaClientConfig;
import com.smarthiring.messaging.KafkaMessages;
import com.smarthiring.messaging.Topics;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.errors.WakeupException;
import org.springframework.context.SmartLifecycle;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

public class KafkaScoringWorker implements SmartLifecycle {
    private static final Duration POLL_TIMEOUT = Duration.ofMillis(250);

    private final String bootstrapServers;
    private final boolean autoStart;
    private final ApplicationScoringProcessor processor;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Consumer<String, byte[]> consumer;
    private Thread workerThread;

    public KafkaScoringWorker(
            String bootstrapServers,
            boolean autoStart,
            ApplicationScoringProcessor processor
    ) {
        this.bootstrapServers = Objects.requireNonNull(bootstrapServers, "bootstrapServers must not be null");
        this.autoStart = autoStart;
        this.processor = Objects.requireNonNull(processor, "processor must not be null");
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        if (bootstrapServers.isBlank()) {
            running.set(false);
            return;
        }
        this.consumer = new KafkaConsumer<>(KafkaClientConfig.consumer(bootstrapServers, Topics.SCORING_WORKERS_GROUP));
        this.consumer.subscribe(List.of(Topics.APPLICATIONS));
        this.workerThread = new Thread(this::runLoop, "kafka-scoring-worker");
        this.workerThread.setDaemon(true);
        this.workerThread.start();
    }

    int pollOnce(Consumer<String, byte[]> activeConsumer) {
        ConsumerRecords<String, byte[]> records = activeConsumer.poll(POLL_TIMEOUT);
        if (records.isEmpty()) {
            return 0;
        }
        int processed = 0;
        for (ConsumerRecord<String, byte[]> record : records) {
            ApplicationMessage message = KafkaMessages.readApplication(record);
            if (processor.process(message)) {
                processed++;
            }
        }
        activeConsumer.commitSync();
        return processed;
    }

    private void runLoop() {
        try {
            while (running.get()) {
                pollOnce(consumer);
            }
        } catch (WakeupException ignored) {
        } finally {
            consumer.close(Duration.ofSeconds(2));
        }
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (consumer != null) {
            consumer.wakeup();
        }
        if (workerThread != null) {
            try {
                workerThread.join(3000);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public boolean isAutoStartup() {
        return autoStart;
    }
}
