package com.smarthiring.scoring;

import com.smarthiring.applications.ApplicationProfileResolutionService;
import com.smarthiring.applications.CvTextParser;
import com.smarthiring.applications.EducationLevel;
import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.messaging.Candidate;
import com.smarthiring.messaging.KafkaMessages;
import com.smarthiring.messaging.Topics;
import com.smarthiring.persistence.ApplicationBatchWriter;
import com.smarthiring.persistence.ApplicationWriteRecord;
import com.smarthiring.ranking.LeaderboardRepository;
import com.smarthiring.ranking.RankedApplicationRecord;
import com.smarthiring.redis.RedisKeySchema;
import com.smarthiring.system.SystemMetricsRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApplicationScoringProcessorTests {

    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @SuppressWarnings("unchecked")
    @Test
    void processorScoresApplicationUpdatesLeaderboardBatchWriterAndMetrics() {
        JobScoringProfileLoader loader = mock(JobScoringProfileLoader.class);
        JobScoringProfile job = new JobScoringProfile(
                2001L,
                1,
                "Backend Python Kafka",
                List.of(new RequiredSkill("python", 5, true), new RequiredSkill("kafka", 5, false)),
                List.of(),
                3.0,
                EducationLevel.BACHELOR,
                new ScoringWeights(0.50, 0.25, 0.25, 0.0)
        );
        when(loader.load(2001L)).thenReturn(Optional.of(job));

        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(hashOps.get("app:app-1", "processing_status")).thenReturn("QUEUED");

        LeaderboardRepository leaderboard = mock(LeaderboardRepository.class);
        ApplicationBatchWriter batchWriter = mock(ApplicationBatchWriter.class);
        SystemMetricsRegistry metrics = new SystemMetricsRegistry(FIXED_CLOCK);

        CompositeScoringResultSink sink = new CompositeScoringResultSink(
                redis, RedisKeySchema.DEFAULT, leaderboard, batchWriter, metrics, FIXED_CLOCK
        );
        ApplicationScoringProcessor processor = new ApplicationScoringProcessor(
                loader,
                new ApplicationProfileResolutionService(new CvTextParser()),
                new CandidateScoringEngine(),
                sink
        );

        ApplicationMessage message = new ApplicationMessage(
                "app-1",
                2001L,
                new Candidate("Sara Ali", "sara@example.com", null, "Cairo"),
                "Python and Kafka engineer with 5 years experience and Master degree",
                null,
                null,
                null,
                NOW,
                NOW
        );

        boolean processed = processor.process(message);

        assertThat(processed).isTrue();
        ArgumentCaptor<RankedApplicationRecord> rankCaptor = ArgumentCaptor.forClass(RankedApplicationRecord.class);
        verify(leaderboard).recordScoredApplication(rankCaptor.capture());
        assertThat(rankCaptor.getValue().score().doubleValue()).isEqualTo(100.0);
        assertThat(rankCaptor.getValue().knockedOut()).isFalse();

        ArgumentCaptor<ApplicationWriteRecord> writeCaptor = ArgumentCaptor.forClass(ApplicationWriteRecord.class);
        verify(batchWriter).enqueueApplication(writeCaptor.capture());
        assertThat(writeCaptor.getValue().processingStatus()).isEqualTo("SCORED");
        assertThat(writeCaptor.getValue().scoredVersion()).isEqualTo(1);
        assertThat(metrics.snapshot(1).applicationsScored()).isEqualTo(1L);
    }

    @SuppressWarnings("unchecked")
    @Test
    void processorSkipsAlreadyScoredVersionForIdempotency() {
        JobScoringProfileLoader loader = mock(JobScoringProfileLoader.class);
        JobScoringProfile job = new JobScoringProfile(
                2001L,
                2,
                "Backend",
                List.of(new RequiredSkill("python", 5, true)),
                List.of(),
                0.0,
                EducationLevel.NONE,
                ScoringWeights.DEFAULT
        );
        when(loader.load(2001L)).thenReturn(Optional.of(job));

        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(hashOps.get("app:app-1", "processing_status")).thenReturn("SCORED");
        when(hashOps.get("app:app-1", "scored_version")).thenReturn("2");

        LeaderboardRepository leaderboard = mock(LeaderboardRepository.class);
        ApplicationBatchWriter batchWriter = mock(ApplicationBatchWriter.class);
        SystemMetricsRegistry metrics = new SystemMetricsRegistry(FIXED_CLOCK);

        CompositeScoringResultSink sink = new CompositeScoringResultSink(
                redis, RedisKeySchema.DEFAULT, leaderboard, batchWriter, metrics, FIXED_CLOCK
        );
        ApplicationScoringProcessor processor = new ApplicationScoringProcessor(
                loader,
                new ApplicationProfileResolutionService(new CvTextParser()),
                new CandidateScoringEngine(),
                sink
        );

        ApplicationMessage message = new ApplicationMessage(
                "app-1",
                2001L,
                new Candidate("Sara Ali", "sara@example.com", null, null),
                "Python",
                List.of("python"),
                1.0,
                "NONE",
                NOW,
                NOW
        );

        assertThat(processor.process(message)).isFalse();
        verify(leaderboard, never()).recordScoredApplication(any());
        verify(batchWriter, never()).enqueueApplication(any());
    }

    @Test
    void workerPollOnceDecodesRecordAndCommitsOffset() {
        ApplicationScoringProcessor processor = mock(ApplicationScoringProcessor.class);
        when(processor.process(any())).thenReturn(true);

        KafkaScoringWorker worker = new KafkaScoringWorker("localhost:9092", false, processor);

        MockConsumer<String, byte[]> consumer = new MockConsumer<>(OffsetResetStrategy.EARLIEST);
        TopicPartition tp = new TopicPartition(Topics.APPLICATIONS, 0);
        consumer.assign(List.of(tp));
        consumer.updateBeginningOffsets(Map.of(tp, 0L));

        ApplicationMessage msg = new ApplicationMessage(
                "app-99",
                2001L,
                new Candidate("Omar", "omar@example.com", null, null),
                "Python engineer",
                List.of("python"),
                3.0,
                "BACHELOR",
                NOW,
                NOW
        );
        byte[] payload = KafkaMessages.applicationRecord(msg).value();
        ConsumerRecord<String, byte[]> record = new ConsumerRecord<>(Topics.APPLICATIONS, 0, 0L, "app-99", payload);
        record.headers().add(new RecordHeader(Topics.SCHEMA_VERSION_HEADER, "1".getBytes(StandardCharsets.UTF_8)));
        consumer.addRecord(record);

        int count = worker.pollOnce(consumer);

        assertThat(count).isEqualTo(1);
        verify(processor).process(msg);
        assertThat(consumer.committed(java.util.Set.of(tp)).get(tp).offset()).isEqualTo(1L);
    }
}
