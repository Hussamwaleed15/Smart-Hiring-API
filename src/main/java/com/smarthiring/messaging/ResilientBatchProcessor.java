package com.smarthiring.messaging;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Processes one poll batch so that a failing record can never kill the consumer thread.
 *
 * <p>Records are handled in order. Offsets of records that succeeded are committed. When a record throws,
 * every partition in the batch is rewound to its first unprocessed record, so the failed record and
 * everything after it are delivered again on the next poll (handlers are idempotent by
 * {@code application_id} / job version). A record that fails {@link #MAX_ATTEMPTS} times in a row is
 * logged and skipped so one poison message cannot block its partition forever.
 */
public final class ResilientBatchProcessor<V> {

    public static final int MAX_ATTEMPTS = 5;
    private static final Logger log = LoggerFactory.getLogger(ResilientBatchProcessor.class);

    @FunctionalInterface
    public interface RecordHandler<V> {
        /** @return a count contribution (e.g. 1 if processed), used for metrics/tests only */
        int handle(ConsumerRecord<String, V> record);
    }

    private final String name;
    private final RecordHandler<V> handler;
    private final Sleeper sleeper;
    private volatile java.util.function.BiConsumer<ConsumerRecord<String, V>, RuntimeException> poisonHandler;

    /** Called for a record that is given up on, before its offset is committed (e.g. to mark the application FAILED). */
    public void setPoisonHandler(java.util.function.BiConsumer<ConsumerRecord<String, V>, RuntimeException> handler) {
        this.poisonHandler = handler;
    }
    private TopicPartition failingPartition;
    private long failingOffset = -1;
    private int failingAttempts;

    @FunctionalInterface
    public interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    public ResilientBatchProcessor(String name, RecordHandler<V> handler) {
        this(name, handler, d -> Thread.sleep(d.toMillis()));
    }

    public ResilientBatchProcessor(String name, RecordHandler<V> handler, Sleeper sleeper) {
        this.name = name;
        this.handler = handler;
        this.sleeper = sleeper;
    }

    public int process(Consumer<String, V> consumer, ConsumerRecords<String, V> records) {
        if (records.isEmpty()) {
            return 0;
        }
        Map<TopicPartition, OffsetAndMetadata> done = new HashMap<>();
        int total = 0;
        for (ConsumerRecord<String, V> record : records) {
            TopicPartition tp = new TopicPartition(record.topic(), record.partition());
            try {
                total += handler.handle(record);
                done.put(tp, new OffsetAndMetadata(record.offset() + 1));
                if (tp.equals(failingPartition) && record.offset() == failingOffset) {
                    clearFailure();
                }
            } catch (RuntimeException exception) {
                if (registerFailure(tp, record.offset()) >= MAX_ATTEMPTS) {
                    log.error("[{}] giving up on record {}@{} after {} failed attempts", name, tp, record.offset(),
                            MAX_ATTEMPTS, exception);
                    var handler = poisonHandler;
                    if (handler != null) {
                        try {
                            handler.accept(record, exception);
                        } catch (RuntimeException handlerError) {
                            log.error("[{}] poison handler failed for {}@{}", name, tp, record.offset(), handlerError);
                        }
                    }
                    done.put(tp, new OffsetAndMetadata(record.offset() + 1));
                    clearFailure();
                    continue;
                }
                log.warn("[{}] record {}@{} failed (attempt {}/{}); batch will be redelivered", name, tp,
                        record.offset(), failingAttempts, MAX_ATTEMPTS, exception);
                commit(consumer, done);
                rewind(consumer, records, done);
                backoff();
                return total;
            }
        }
        commit(consumer, done);
        return total;
    }

    private void commit(Consumer<String, V> consumer, Map<TopicPartition, OffsetAndMetadata> done) {
        if (!done.isEmpty()) {
            consumer.commitSync(done);
        }
    }

    /** Seek every partition of the batch back to its first record that was not processed. */
    private void rewind(Consumer<String, V> consumer, ConsumerRecords<String, V> records,
                        Map<TopicPartition, OffsetAndMetadata> done) {
        for (TopicPartition tp : records.partitions()) {
            long first = records.records(tp).get(0).offset();
            OffsetAndMetadata processed = done.get(tp);
            consumer.seek(tp, processed == null ? first : processed.offset());
        }
    }

    private int registerFailure(TopicPartition tp, long offset) {
        if (tp.equals(failingPartition) && offset == failingOffset) {
            failingAttempts++;
        } else {
            failingPartition = tp;
            failingOffset = offset;
            failingAttempts = 1;
        }
        return failingAttempts;
    }

    private void clearFailure() {
        failingPartition = null;
        failingOffset = -1;
        failingAttempts = 0;
    }

    private void backoff() {
        long millis = Math.min(5000L, 200L * (1L << Math.min(failingAttempts, 5)));
        try {
            sleeper.sleep(Duration.ofMillis(millis));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
