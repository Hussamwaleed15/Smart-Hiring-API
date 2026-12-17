package com.smarthiring.scoring;

import com.smarthiring.messaging.KafkaClientConfig;
import com.smarthiring.messaging.KafkaMessages;
import com.smarthiring.messaging.ResilientBatchProcessor;
import com.smarthiring.messaging.RescoreMessage;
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

public class KafkaRescoreCoordinatorWorker implements SmartLifecycle {
    private static final String COORDINATOR_GROUP = "rescore-coordinator";
    private static final Duration POLL_TIMEOUT = Duration.ofMillis(250);
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(KafkaRescoreCoordinatorWorker.class);
    private final ResilientBatchProcessor<byte[]> batchProcessor;

    private final String bootstrapServers;
    private final boolean autoStart;
    private final RescoreCoordinatorService coordinatorService;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Consumer<String, byte[]> consumer;
    private Thread workerThread;

    public KafkaRescoreCoordinatorWorker(
            String bootstrapServers,
            boolean autoStart,
            RescoreCoordinatorService coordinatorService
    ) {
        this.bootstrapServers = Objects.requireNonNull(bootstrapServers, "bootstrapServers must not be null");
        this.autoStart = autoStart;
        this.coordinatorService = Objects.requireNonNull(coordinatorService, "coordinatorService must not be null");
        this.batchProcessor = new ResilientBatchProcessor<>(
                "rescore-coordinator", record -> this.coordinatorService.handleRescoreEvent(KafkaMessages.readRescore(record)));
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
        this.consumer = new KafkaConsumer<>(KafkaClientConfig.consumer(bootstrapServers, COORDINATOR_GROUP));
        this.consumer.subscribe(List.of(Topics.RESCORE));
        this.workerThread = new Thread(this::runLoop, "kafka-rescore-coordinator");
        this.workerThread.setDaemon(true);
        this.workerThread.start();
    }

    int pollOnce(Consumer<String, byte[]> activeConsumer) {
        ConsumerRecords<String, byte[]> records = activeConsumer.poll(POLL_TIMEOUT);
        return batchProcessor.process(activeConsumer, records);
    }

    private void runLoop() {
        try {
            while (running.get()) {
                try {
                    pollOnce(consumer);
                } catch (WakeupException wakeup) {
                    throw wakeup;
                } catch (RuntimeException unexpected) {
                    // Never let an unexpected error end the consumer thread: log, back off, keep polling.
                    LOG.error("{} poll loop error; continuing", Thread.currentThread().getName(), unexpected);
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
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
