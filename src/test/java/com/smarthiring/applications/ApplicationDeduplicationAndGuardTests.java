package com.smarthiring.applications;

import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.messaging.Candidate;
import com.smarthiring.messaging.Topics;
import com.smarthiring.redis.RedisKeySchema;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApplicationDeduplicationAndGuardTests {

    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @SuppressWarnings("unchecked")
    @Test
    void reserveReturnsReservedWhenHsetnxSucceeds() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(hashOps.get("app:app-1", "job_id")).thenReturn(null);
        when(hashOps.putIfAbsent("job:2001:emails", "sara@example.com", "app-1")).thenReturn(true);

        RedisApplicationDeduplicationStore store = new RedisApplicationDeduplicationStore(
                redis, RedisKeySchema.DEFAULT, new ApplicationJsonCodec()
        );

        assertThat(store.reserve(2001L, "sara@example.com", "app-1"))
                .isEqualTo(EmailReservationStatus.RESERVED);
    }

    @SuppressWarnings("unchecked")
    @Test
    void reserveReturnsIdempotentReplayWhenSameApplicationIdExists() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(hashOps.get("app:app-1", "job_id")).thenReturn(null);
        when(hashOps.putIfAbsent("job:2001:emails", "sara@example.com", "app-1")).thenReturn(false);
        when(hashOps.get("job:2001:emails", "sara@example.com")).thenReturn("app-1");

        RedisApplicationDeduplicationStore store = new RedisApplicationDeduplicationStore(
                redis, RedisKeySchema.DEFAULT, new ApplicationJsonCodec()
        );

        assertThat(store.reserve(2001L, "sara@example.com", "app-1"))
                .isEqualTo(EmailReservationStatus.IDEMPOTENT_REPLAY);
    }

    @SuppressWarnings("unchecked")
    @Test
    void reserveReturnsDuplicateEmailWhenDifferentApplicationIdOwnsEmail() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(hashOps.get("app:app-2", "job_id")).thenReturn(null);
        when(hashOps.putIfAbsent("job:2001:emails", "sara@example.com", "app-2")).thenReturn(false);
        when(hashOps.get("job:2001:emails", "sara@example.com")).thenReturn("app-1");

        RedisApplicationDeduplicationStore store = new RedisApplicationDeduplicationStore(
                redis, RedisKeySchema.DEFAULT, new ApplicationJsonCodec()
        );

        assertThat(store.reserve(2001L, "sara@example.com", "app-2"))
                .isEqualTo(EmailReservationStatus.DUPLICATE_EMAIL);
    }

    @SuppressWarnings("unchecked")
    @Test
    void releaseReservationOnlyDeletesMatchingOwner() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(hashOps.get("job:2001:emails", "sara@example.com")).thenReturn("app-1");

        RedisApplicationDeduplicationStore store = new RedisApplicationDeduplicationStore(
                redis, RedisKeySchema.DEFAULT, new ApplicationJsonCodec()
        );

        store.releaseReservation(2001L, "sara@example.com", "app-2");
        verify(hashOps, never()).delete("job:2001:emails", "sara@example.com");

        store.releaseReservation(2001L, "sara@example.com", "app-1");
        verify(hashOps).delete("job:2001:emails", "sara@example.com");
    }

    @SuppressWarnings("unchecked")
    @Test
    void writeQueuedStubPopulatesAppHashAndIncrementsCounters() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hashOps);

        RedisApplicationDeduplicationStore store = new RedisApplicationDeduplicationStore(
                redis, RedisKeySchema.DEFAULT, new ApplicationJsonCodec()
        );
        QueuedApplicationStub stub = new QueuedApplicationStub(
                "app-1", 2001L, 2, "Sara Ali", "sara@example.com", "+2010", "Cairo",
                List.of("python", "kafka"), 5.0, "MASTER", NOW
        );

        store.writeQueuedStub(stub);

        ArgumentCaptor<Map<String, String>> mapCaptor = ArgumentCaptor.forClass(Map.class);
        verify(hashOps).putAll(eq("app:app-1"), mapCaptor.capture());
        assertThat(mapCaptor.getValue())
                .containsEntry("processing_status", "QUEUED")
                .containsEntry("decision", "NEW")
                .containsEntry("job_id", "2001")
                .containsEntry("job_version", "2")
                .containsEntry("email", "sara@example.com");
        verify(hashOps).increment("job:2001", "received", 1L);
        verify(hashOps).increment("job:2001", "queued", 1L);
    }

    @SuppressWarnings("unchecked")
    @Test
    void jobGuardAcceptsOpenJobAndRejectsClosedOrExpiredJob() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        ObjectProvider<JdbcTemplate> jdbcProvider = mock(ObjectProvider.class);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(jdbcProvider.getIfAvailable()).thenReturn(null);

        RedisBackedApplicationJobGuard guard = new RedisBackedApplicationJobGuard(
                redis, RedisKeySchema.DEFAULT, jdbcProvider, FIXED_CLOCK
        );

        when(hashOps.entries("job:2001")).thenReturn(Map.of(
                "status", "OPEN",
                "version", "3",
                "closes_at", "2026-12-20T00:00:00Z"
        ));
        JobEligibilitySnapshot open = guard.requireOpenJob(2001L);
        assertThat(open.version()).isEqualTo(3);

        when(hashOps.entries("job:2002")).thenReturn(Map.of(
                "status", "CLOSED",
                "version", "1"
        ));
        assertThatThrownBy(() -> guard.requireOpenJob(2002L))
                .isInstanceOf(ApplicationContractException.class)
                .extracting("errorCode")
                .isEqualTo(ApplicationErrorCode.JOB_CLOSED);

        when(hashOps.entries("job:2003")).thenReturn(Map.of(
                "status", "OPEN",
                "version", "1",
                "closes_at", "2026-12-15T23:59:59Z"
        ));
        assertThatThrownBy(() -> guard.requireOpenJob(2003L))
                .isInstanceOf(ApplicationContractException.class)
                .extracting("errorCode")
                .isEqualTo(ApplicationErrorCode.JOB_CLOSED);

        when(hashOps.entries("job:9999")).thenReturn(Map.of());
        assertThatThrownBy(() -> guard.requireOpenJob(9999L))
                .isInstanceOf(ApplicationContractException.class)
                .extracting("errorCode")
                .isEqualTo(ApplicationErrorCode.JOB_NOT_FOUND);
    }

    @SuppressWarnings("unchecked")
    @Test
    void kafkaPublisherSendsRecordKeyedByApplicationIdWithSchemaHeader() {
        Producer<String, byte[]> producer = mock(Producer.class);
        RecordMetadata metadata = new RecordMetadata(
                new TopicPartition(Topics.APPLICATIONS, 0), 0L, 0, 0L, 0, 0
        );
        when(producer.send(any())).thenReturn(CompletableFuture.completedFuture(metadata));

        KafkaApplicationEventPublisher publisher = new KafkaApplicationEventPublisher(
                producer, Duration.ofSeconds(2)
        );
        ApplicationMessage message = new ApplicationMessage(
                "run1-2001-0001",
                2001L,
                new Candidate("Sara Ali", "sara@example.com", null, "Cairo"),
                "Python backend engineer",
                List.of("python"),
                5.0,
                "MASTER",
                NOW,
                NOW
        );

        publisher.publish(message);

        ArgumentCaptor<ProducerRecord<String, byte[]>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(producer).send(captor.capture());
        ProducerRecord<String, byte[]> sent = captor.getValue();
        assertThat(sent.topic()).isEqualTo(Topics.APPLICATIONS);
        assertThat(sent.key()).isEqualTo("run1-2001-0001");
        assertThat(new String(sent.headers().lastHeader(Topics.SCHEMA_VERSION_HEADER).value(), StandardCharsets.UTF_8))
                .isEqualTo("1");
    }

    @SuppressWarnings("unchecked")
    @Test
    void kafkaPublisherMapsBrokerFailureTo503Unavailable() {
        Producer<String, byte[]> producer = mock(Producer.class);
        CompletableFuture<RecordMetadata> failed = new CompletableFuture<>();
        failed.completeExceptionally(new QueryTimeoutException("broker down"));
        when(producer.send(any())).thenReturn(failed);

        KafkaApplicationEventPublisher publisher = new KafkaApplicationEventPublisher(
                producer, Duration.ofSeconds(2)
        );
        ApplicationMessage message = new ApplicationMessage(
                "run1-2001-0002",
                2001L,
                new Candidate("Omar", "omar@example.com", null, null),
                "Java developer",
                null,
                null,
                null,
                NOW,
                NOW
        );

        assertThatThrownBy(() -> publisher.publish(message))
                .isInstanceOf(ApplicationContractException.class)
                .extracting("errorCode")
                .isEqualTo(ApplicationErrorCode.UNAVAILABLE);
    }
}
