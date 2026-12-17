package com.smarthiring.scoring;

import com.smarthiring.applications.ApplicationContractException;
import com.smarthiring.applications.ApplicationErrorCode;
import com.smarthiring.applications.ApplicationEventPublisher;
import com.smarthiring.jobs.RescoreEventPublisher;
import com.smarthiring.messaging.ApplicationMessage;
import com.smarthiring.messaging.Candidate;
import com.smarthiring.messaging.KafkaMessages;
import com.smarthiring.messaging.RescoreMessage;
import com.smarthiring.messaging.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RescoreCoordinatorTests {

    private static final Instant NOW = Instant.parse("2026-12-16T00:00:00Z");

    private RescoreApplicationSource source;
    private ApplicationEventPublisher appPublisher;
    private RescoreEventPublisher rescorePublisher;
    private RescoreCoordinatorService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        source = mock(RescoreApplicationSource.class);
        appPublisher = mock(ApplicationEventPublisher.class);
        rescorePublisher = mock(RescoreEventPublisher.class);
        service = new RescoreCoordinatorService(source, appPublisher, rescorePublisher);
        mockMvc = MockMvcBuilders.standaloneSetup(new ForceRescoreController(service)).build();
    }

    @Test
    void forceRescoreEndpointPublishesRescoreEventAndReturns202() throws Exception {
        when(source.findCurrentJobVersion(2001L)).thenReturn(Optional.of(3));

        mockMvc.perform(post("/api/v1/jobs/2001/rescore"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"))
                .andExpect(jsonPath("$.job_id").value(2001))
                .andExpect(jsonPath("$.version").value(3));

        verify(rescorePublisher).publish(2001L, 3);
    }

    @Test
    void forceRescoreReturns404WhenJobMissing() throws Exception {
        when(source.findCurrentJobVersion(9999L)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/v1/jobs/9999/rescore"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));

        assertThatThrownBy(() -> service.triggerForceRescore(9999L))
                .isInstanceOf(ApplicationContractException.class)
                .extracting("errorCode")
                .isEqualTo(ApplicationErrorCode.JOB_NOT_FOUND);
    }

    @Test
    void handleRescoreEventFansOutAllApplicationsAndSkipsStaleVersions() {
        ApplicationMessage m1 = new ApplicationMessage(
                "app-1", 2001L, new Candidate("Sara", "sara@example.com", null, null),
                "Python", List.of("python"), 4.0, "BACHELOR", NOW, NOW
        );
        ApplicationMessage m2 = new ApplicationMessage(
                "app-2", 2001L, new Candidate("Omar", "omar@example.com", null, null),
                "Java", List.of("java"), 2.0, "MASTER", NOW, NOW
        );

        when(source.findCurrentJobVersion(2001L)).thenReturn(Optional.of(2));
        when(source.loadApplicationsForJob(2001L)).thenReturn(List.of(m1, m2));

        int count = service.handleRescoreEvent(new RescoreMessage(2001L, 2L));
        assertThat(count).isEqualTo(2);
        verify(appPublisher, times(2)).publish(any());
        verify(source).recordRescoreCompleted(eq(2001L), eq(2), anyInt());

        when(source.findCurrentJobVersion(2001L)).thenReturn(Optional.of(4));
        int staleCount = service.handleRescoreEvent(new RescoreMessage(2001L, 2L));
        assertThat(staleCount).isEqualTo(0);
        verify(source, never()).recordRescoreCompleted(eq(2001L), eq(4), anyInt());
    }

    @Test
    void rescoreWorkerPollOnceProcessesMessageAndCommitsOffset() {
        RescoreCoordinatorService mockService = mock(RescoreCoordinatorService.class);
        when(mockService.handleRescoreEvent(any())).thenReturn(2);
        KafkaRescoreCoordinatorWorker worker = new KafkaRescoreCoordinatorWorker("localhost:9092", false, mockService);

        MockConsumer<String, byte[]> consumer = new MockConsumer<>(OffsetResetStrategy.EARLIEST);
        TopicPartition tp = new TopicPartition(Topics.RESCORE, 0);
        consumer.assign(List.of(tp));
        consumer.updateBeginningOffsets(Map.of(tp, 0L));

        byte[] payload = KafkaMessages.rescoreRecord(new RescoreMessage(2001L, 3L)).value();
        ConsumerRecord<String, byte[]> record = new ConsumerRecord<>(Topics.RESCORE, 0, 0L, "2001", payload);
        record.headers().add(new RecordHeader(Topics.SCHEMA_VERSION_HEADER, "1".getBytes(StandardCharsets.UTF_8)));
        consumer.addRecord(record);

        int processed = worker.pollOnce(consumer);
        assertThat(processed).isEqualTo(2);
        assertThat(consumer.committed(java.util.Set.of(tp)).get(tp).offset()).isEqualTo(1L);
    }
}
