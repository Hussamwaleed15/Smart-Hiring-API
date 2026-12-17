package com.smarthiring.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

class ResilientBatchProcessorTest {

    private static final TopicPartition TP = new TopicPartition("applications", 0);

    private MockConsumer<String, String> consumerWith(String... values) {
        MockConsumer<String, String> consumer = new MockConsumer<>(OffsetResetStrategy.EARLIEST);
        consumer.assign(List.of(TP));
        consumer.updateBeginningOffsets(Map.of(TP, 0L));
        for (int i = 0; i < values.length; i++) {
            consumer.addRecord(new ConsumerRecord<>(TP.topic(), TP.partition(), i, "k" + i, values[i]));
        }
        return consumer;
    }

    private Long committed(MockConsumer<String, String> consumer) {
        OffsetAndMetadata meta = consumer.committed(Set.of(TP)).get(TP);
        return meta == null ? null : meta.offset();
    }

    @Test
    void failingRecordDoesNotThrowCommitsPriorRecordsAndIsRedelivered() {
        AtomicInteger calls = new AtomicInteger();
        List<String> handled = new ArrayList<>();
        ResilientBatchProcessor<String> processor = new ResilientBatchProcessor<>("test", record -> {
            if (record.value().equals("bad") && calls.getAndIncrement() == 0) {
                throw new IllegalStateException("transient");
            }
            handled.add(record.value());
            return 1;
        }, d -> { });
        MockConsumer<String, String> consumer = consumerWith("a", "bad", "c");

        int first = processor.process(consumer, consumer.poll(Duration.ZERO));
        assertThat(first).isEqualTo(1);
        assertThat(committed(consumer)).isEqualTo(1L);   // "a" committed, "bad" not
        assertThat(consumer.position(TP)).isEqualTo(1L);  // rewound to the failed record

        // MockConsumer does not re-read after seek, so feed the redelivery explicitly.
        consumer.addRecord(new ConsumerRecord<>(TP.topic(), 0, 1, "k1", "bad"));
        consumer.addRecord(new ConsumerRecord<>(TP.topic(), 0, 2, "k2", "c"));
        int second = processor.process(consumer, consumer.poll(Duration.ZERO));
        assertThat(second).isEqualTo(2);
        assertThat(handled).containsExactly("a", "bad", "c");
        assertThat(committed(consumer)).isEqualTo(3L);
    }

    @Test
    void poisonRecordIsSkippedAfterMaxAttempts() {
        ResilientBatchProcessor<String> processor = new ResilientBatchProcessor<>("test", record -> {
            if (record.value().equals("poison")) {
                throw new IllegalArgumentException("always fails");
            }
            return 1;
        }, d -> { });
        MockConsumer<String, String> consumer = consumerWith("poison");
        processor.process(consumer, consumer.poll(Duration.ZERO));
        for (int attempt = 2; attempt <= ResilientBatchProcessor.MAX_ATTEMPTS; attempt++) {
            assertThat(committed(consumer)).isNull();
            consumer.addRecord(new ConsumerRecord<>(TP.topic(), 0, 0, "k0", "poison"));
            processor.process(consumer, consumer.poll(Duration.ZERO));
        }
        assertThat(committed(consumer)).isEqualTo(1L);
    }
}
