package com.smarthiring.messaging;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs against a real Kafka broker started by Testcontainers (needs Docker).
 * The broker has topic auto-creation disabled, exactly like compose.yaml.
 * Every test uses its own application ids and consumer groups, so tests do not disturb each other.
 */
@Tag("integration")
class KafkaMessagingIntegrationTests {
    private static final Duration WAIT = Duration.ofSeconds(45);
    private static KafkaContainer kafka;
    private static String bootstrap;

    @BeforeAll
    static void startBroker() throws Exception {
        kafka = new KafkaContainer(DockerImageName.parse("apache/kafka:3.9.1"))
                .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");
        kafka.start();
        bootstrap = kafka.getBootstrapServers();
        TestTopicProvisioner.provision(bootstrap);
    }

    @AfterAll
    static void stopBroker() {
        if (kafka != null) {
            kafka.stop();
        }
    }

    // ---- topics ---------------------------------------------------------------------------------------------

    @Test
    void topicsOnTheBrokerMatchTheCatalog() throws Exception {
        TestTopicProvisioner.provision(bootstrap); // second run must change nothing and not fail
        try (Admin admin = admin()) {
            for (TopicSpec spec : TopicCatalog.load()) {
                TopicDescription description = admin.describeTopics(List.of(spec.name())).allTopicNames().get().get(spec.name());
                assertEquals(spec.partitions(), description.partitions().size(), spec.name() + " partitions");
                var resource = new ConfigResource(ConfigResource.Type.TOPIC, spec.name());
                var config = admin.describeConfigs(List.of(resource)).all().get().get(resource);
                assertEquals(Long.toString(spec.retentionMs()), config.get("retention.ms").value(), spec.name() + " retention");
                assertEquals(Integer.toString(spec.maxMessageBytes()), config.get("max.message.bytes").value(), spec.name() + " max size");
            }
        }
    }

    @Test
    void aTopicThatIsNotInTheCatalogIsNotCreatedAutomatically() throws Exception {
        String name = "no-such-topic-" + UUID.randomUUID();
        Map<String, Object> config = new HashMap<>(KafkaClientConfig.producer(bootstrap));
        config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 3000);
        try (KafkaProducer<String, byte[]> producer = new KafkaProducer<>(config)) {
            Future<RecordMetadata> result = producer.send(new ProducerRecord<>(name, "k", new byte[] {1}));
            assertThrows(ExecutionException.class, () -> result.get(30, TimeUnit.SECONDS));
        }
        try (Admin admin = admin()) {
            assertFalse(admin.listTopics().names().get().contains(name));
        }
    }

    // ---- producer -> consumer ------------------------------------------------------------------------------

    @Test
    void applicationsReachTheConsumerOnTheKeyPartitionWithTheVersionHeader() throws Exception {
        String run = "keys-" + UUID.randomUUID();
        List<ApplicationMessage> sent = new ArrayList<>();
        for (int n = 0; n < 60; n++) {
            sent.add(application(run + "-" + n, "cv " + n));
        }
        send(sent);

        List<ConsumerRecord<String, byte[]>> received = consume("g-" + UUID.randomUUID(), Topics.APPLICATIONS, run, sent.size(), false);

        assertEquals(sent.size(), received.size());
        Set<Integer> partitionsUsed = new HashSet<>();
        for (ConsumerRecord<String, byte[]> record : received) {
            assertEquals(KeyPartitioning.partitionFor(record.key(), 24), record.partition(), "partition of " + record.key());
            assertEquals("1", KafkaMessages.schemaVersionOf(record));
            assertEquals(record.key(), KafkaMessages.readApplication(record).applicationId());
            partitionsUsed.add(record.partition());
        }
        assertTrue(partitionsUsed.size() >= 10, "keys spread over partitions: " + partitionsUsed.size());
    }

    @Test
    void rescoreMessagesAreKeyedByJobId() throws Exception {
        long job = 9_000_000L + (System.nanoTime() % 100_000);
        send(List.of(new RescoreMessage(job, 2L)));
        List<ConsumerRecord<String, byte[]>> received = consume("g-" + UUID.randomUUID(), Topics.RESCORE, Long.toString(job), 1, false);
        assertEquals(1, received.size());
        assertEquals(Long.toString(job), received.get(0).key());
        assertEquals(new RescoreMessage(job, 2L), KafkaMessages.readRescore(received.get(0)));
    }

    @Test
    void aMaximumSizeCvTravelsThroughTheBroker() throws Exception {
        String run = "big-" + UUID.randomUUID();
        // The contract allows 100 000 characters. 'é' takes 2 bytes in UTF-8, so this is about 200 KB.
        ApplicationMessage ascii = application(run + "-a", "a".repeat(100_000));
        ApplicationMessage twoBytes = application(run + "-b", "é".repeat(100_000));
        send(List.of(ascii, twoBytes));

        List<ConsumerRecord<String, byte[]>> received = consume("g-" + UUID.randomUUID(), Topics.APPLICATIONS, run, 2, false);

        assertEquals(2, received.size());
        for (ConsumerRecord<String, byte[]> record : received) {
            assertEquals(100_000, KafkaMessages.readApplication(record).cvText().length());
        }
    }

    @Test
    void aMessageAboveTheSizeLimitIsRefusedInsteadOfLost() throws Exception {
        ApplicationMessage tooBig = application("too-big-" + UUID.randomUUID(), "a".repeat(1_500_000));
        try (KafkaProducer<String, byte[]> producer = new KafkaProducer<>(KafkaClientConfig.producer(bootstrap))) {
            ExecutionException failure = assertThrows(ExecutionException.class,
                    () -> producer.send(KafkaMessages.applicationRecord(tooBig)).get(30, TimeUnit.SECONDS));
            assertInstanceOf(RecordTooLargeException.class, failure.getCause());
        }
    }

    // ---- duplicates and replay -----------------------------------------------------------------------------

    @Test
    void aDuplicateIsDeliveredTwiceAndOneApplicationIdRemainsAfterDeduplication() throws Exception {
        String run = "dup-" + UUID.randomUUID();
        ApplicationMessage message = application(run + "-1", "same application sent twice");
        send(List.of(message, message));

        List<ConsumerRecord<String, byte[]>> received = consume("g-" + UUID.randomUUID(), Topics.APPLICATIONS, run, 2, false);

        assertEquals(2, received.size(), "Kafka delivers both copies");
        Set<String> processed = new HashSet<>();
        int effects = 0;
        for (ConsumerRecord<String, byte[]> record : received) {
            if (processed.add(KafkaMessages.readApplication(record).applicationId())) {
                effects++; // the consumer's idempotency rule: act only the first time an application_id is seen
            }
        }
        assertEquals(1, effects);
    }

    @Test
    void aNewConsumerGroupReplaysTheSameMessagesFromTheBeginning() throws Exception {
        String run = "replay-" + UUID.randomUUID();
        List<ApplicationMessage> sent = new ArrayList<>();
        for (int n = 0; n < 10; n++) {
            sent.add(application(run + "-" + n, "cv " + n));
        }
        send(sent);

        var first = consume("g-" + UUID.randomUUID(), Topics.APPLICATIONS, run, 10, true);
        var replay = consume("g-" + UUID.randomUUID(), Topics.APPLICATIONS, run, 10, true);

        assertEquals(10, first.size());
        assertEquals(positions(first), positions(replay), "same partitions and offsets are read again");
    }

    @Test
    void uncommittedMessagesAreRedeliveredAndCommittedOnesAreNot() throws Exception {
        String run = "commit-" + UUID.randomUUID();
        String group = "g-" + UUID.randomUUID();
        send(List.of(application(run + "-1", "a"), application(run + "-2", "b"), application(run + "-3", "c")));

        assertEquals(3, consume(group, Topics.APPLICATIONS, run, 3, false).size(), "first read, crash before commit");
        assertEquals(3, consume(group, Topics.APPLICATIONS, run, 3, true).size(), "nothing was committed, so again");
        assertEquals(0, consume(group, Topics.APPLICATIONS, run, 0, false, Duration.ofSeconds(6)).size(), "committed, so no more");
    }

    // ---- broker failure ------------------------------------------------------------------------------------

    @Test
    void theProducerDeliversAMessageSentWhileTheBrokerWasPaused() throws Exception {
        String run = "pause-" + UUID.randomUUID();
        try (KafkaProducer<String, byte[]> producer = new KafkaProducer<>(KafkaClientConfig.producer(bootstrap))) {
            producer.send(KafkaMessages.applicationRecord(application(run + "-warmup", "warm up the metadata"))).get(30, TimeUnit.SECONDS);

            kafka.getDockerClient().pauseContainerCmd(kafka.getContainerId()).exec();
            Future<RecordMetadata> pending;
            try {
                pending = producer.send(KafkaMessages.applicationRecord(application(run + "-during", "sent while paused")));
                Thread.sleep(3000);
                assertFalse(pending.isDone(), "the broker cannot answer while paused");
            } finally {
                kafka.getDockerClient().unpauseContainerCmd(kafka.getContainerId()).exec();
            }

            RecordMetadata metadata = pending.get(60, TimeUnit.SECONDS);
            assertTrue(metadata.offset() >= 0);
        }
        var received = consume("g-" + UUID.randomUUID(), Topics.APPLICATIONS, run, 2, false);
        assertEquals(2, received.size(), "the warm-up and the paused message both arrived");
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private static ApplicationMessage application(String id, String cv) {
        return new ApplicationMessage(id, 2001L, new Candidate("Omar Hassan", id + "@example.com", null, null),
                cv, null, null, null, null, Instant.parse("2025-02-01T09:12:05Z"));
    }

    private static void send(List<?> messages) throws Exception {
        try (KafkaProducer<String, byte[]> producer = new KafkaProducer<>(KafkaClientConfig.producer(bootstrap))) {
            List<Future<RecordMetadata>> results = new ArrayList<>();
            for (Object message : messages) {
                ProducerRecord<String, byte[]> record = message instanceof ApplicationMessage application
                        ? KafkaMessages.applicationRecord(application)
                        : KafkaMessages.rescoreRecord((RescoreMessage) message);
                results.add(producer.send(record));
            }
            producer.flush();
            for (Future<RecordMetadata> result : results) {
                result.get(30, TimeUnit.SECONDS);
            }
        }
    }

    private static List<ConsumerRecord<String, byte[]>> consume(String group, String topic, String keyPrefix, int expected,
                                                                boolean commit) {
        return consume(group, topic, keyPrefix, expected, commit, WAIT);
    }

    /** Reads records whose key starts with keyPrefix until {@code expected} are found or the time is up. */
    private static List<ConsumerRecord<String, byte[]>> consume(String group, String topic, String keyPrefix, int expected,
                                                                boolean commit, Duration timeout) {
        List<ConsumerRecord<String, byte[]>> found = new ArrayList<>();
        long deadline = System.nanoTime() + timeout.toNanos();
        try (KafkaConsumer<String, byte[]> consumer = new KafkaConsumer<>(KafkaClientConfig.consumer(bootstrap, group))) {
            consumer.subscribe(List.of(topic));
            while (System.nanoTime() < deadline && (expected == 0 || found.size() < expected)) {
                ConsumerRecords<String, byte[]> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, byte[]> record : records) {
                    if (record.key() != null && record.key().startsWith(keyPrefix)) {
                        found.add(record);
                    }
                }
            }
            if (commit) {
                consumer.commitSync();
            }
        }
        return found;
    }

    private static List<String> positions(List<ConsumerRecord<String, byte[]>> records) {
        return records.stream().map(r -> r.partition() + "@" + r.offset()).sorted().toList();
    }

    private static Admin admin() {
        return Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap));
    }
}
