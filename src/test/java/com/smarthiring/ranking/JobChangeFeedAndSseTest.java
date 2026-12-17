package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.system.SystemMetricsRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JobChangeFeedAndSseTest {

    private ObjectMapper objectMapper;
    private InMemoryChangeFeedRepository repository;
    private SystemMetricsRegistry metricsRegistry;
    private JobSseStreamHub streamHub;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        repository = new InMemoryChangeFeedRepository(objectMapper);
        metricsRegistry = new SystemMetricsRegistry(Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC));
        streamHub = new JobSseStreamHub(repository, objectMapper, metricsRegistry, false);
        mockMvc = MockMvcBuilders.standaloneSetup(new JobChangeFeedController(repository, streamHub)).build();
    }

    @Test
    void returnsOrderedChangesAdvancesCursorOverFilteredTypesAndMarksTruncation() throws Exception {
        repository.registerJob(2001L);
        repository.append(2001L, "{\"seq\":10,\"type\":\"APPLICATION_SCORED\",\"application_id\":\"a1\",\"score\":80.0}");
        repository.append(2001L, "{\"seq\":11,\"type\":\"TOP_CHANGED\",\"top\":[]}");
        repository.append(2001L, "{\"seq\":12,\"type\":\"DECISION_CHANGED\",\"application_id\":\"a1\",\"decision\":\"SHORTLISTED\"}");
        repository.append(2001L, "{\"seq\":13,\"type\":\"JOB_UPDATED\",\"version\":2}");

        mockMvc.perform(get("/api/v1/jobs/2001/changes")
                        .param("after_seq", "10")
                        .param("limit", "10")
                        .param("types", "TOP_CHANGED,JOB_UPDATED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.job_id").value(2001))
                .andExpect(jsonPath("$.next_seq").value(13))
                .andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.changes", hasSize(2)))
                .andExpect(jsonPath("$.changes[0].seq").value(11))
                .andExpect(jsonPath("$.changes[1].seq").value(13));

        mockMvc.perform(get("/api/v1/jobs/2001/changes")
                        .param("after_seq", "5")
                        .param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.truncated").value(true))
                .andExpect(jsonPath("$.next_seq").value(11))
                .andExpect(jsonPath("$.changes", hasSize(2)));
    }

    @Test
    void returns404ForMissingJobAnd400ForInvalidParams() throws Exception {
        mockMvc.perform(get("/api/v1/jobs/9999/changes"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("JOB_NOT_FOUND"));

        repository.registerJob(2001L);
        mockMvc.perform(get("/api/v1/jobs/2001/changes").param("after_seq", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void replaysMissedEventsWithoutDuplicatesAndSendsHeartbeatAndStats() {
        repository.registerJob(2001L);
        repository.setStats(2001L, new JobStreamStats(100, 95, 5, 42.0));
        repository.append(2001L, "{\"seq\":1,\"type\":\"TOP_CHANGED\",\"top\":[]}");
        repository.append(2001L, "{\"seq\":2,\"type\":\"DECISION_CHANGED\",\"application_id\":\"a1\",\"decision\":\"HIRED\"}");

        RecordingSseEmitter emitter = new RecordingSseEmitter(false);
        streamHub.subscribeWithEmitter(2001L, 0L, Set.of(), emitter);

        assertEquals(1, streamHub.activeSubscribers(2001L));
        assertEquals(1L, metricsRegistry.snapshot(1).sseClients());
        assertEquals(2, emitter.sentPayloads.size());

        streamHub.broadcastRawEvent(2001L, "{\"seq\":2,\"type\":\"DECISION_CHANGED\",\"application_id\":\"a1\",\"decision\":\"HIRED\"}");
        assertEquals(2, emitter.sentPayloads.size());

        streamHub.broadcastRawEvent(2001L, "{\"seq\":3,\"type\":\"JOB_CLOSED\"}");
        assertEquals(3, emitter.sentPayloads.size());

        streamHub.sendHeartbeats();
        streamHub.sendStatsTick();
        assertEquals(5, emitter.sentPayloads.size());
        assertTrue(emitter.sentPayloads.get(3).contains("ping"));
        assertTrue(emitter.sentPayloads.get(4).contains("STATS"));
    }

    @Test
    void isolatesSlowFailingClientWithoutAffectingHealthySubscribers() {
        repository.registerJob(2001L);
        RecordingSseEmitter slowClient = new RecordingSseEmitter(true);
        RecordingSseEmitter healthyClient = new RecordingSseEmitter(false);

        streamHub.subscribeWithEmitter(2001L, 0L, Set.of(), slowClient);
        streamHub.subscribeWithEmitter(2001L, 0L, Set.of(), healthyClient);
        assertEquals(2, streamHub.activeSubscribers(2001L));

        streamHub.broadcastRawEvent(2001L, "{\"seq\":1,\"type\":\"TOP_CHANGED\",\"top\":[]}");

        assertEquals(1, streamHub.activeSubscribers(2001L));
        assertEquals(1L, metricsRegistry.snapshot(1).sseClients());
        assertEquals(1, healthyClient.sentPayloads.size());
    }

    @Test
    void stuckClientAndFailingStatsReadDoNotStopStatsForOtherClients() throws Exception {
        // Regression: STATS stopped for every client on the running stack. One client that stops reading used to
        // block the single scheduler thread inside a socket write, and an exception thrown inside a periodic task
        // cancels it silently. Uses the production configuration (background tasks + delivery pool).
        java.util.concurrent.atomic.AtomicInteger statsReads = new java.util.concurrent.atomic.AtomicInteger();
        ChangeFeedRepository flaky = new ChangeFeedRepository() {
            @Override
            public boolean jobExists(long jobId) {
                return true;
            }

            @Override
            public ChangeFeedResponse fetchChanges(long jobId, long afterSeq, int limit, Set<String> types) {
                return new ChangeFeedResponse(jobId, afterSeq, false, List.of());
            }

            @Override
            public JobStreamStats readJobStreamStats(long jobId) {
                if (statsReads.incrementAndGet() == 1) {
                    throw new IllegalStateException("redis hiccup");
                }
                return new JobStreamStats(3, 2, 1, 0.0);
            }
        };
        JobSseStreamHub hub = new JobSseStreamHub(flaky, objectMapper, metricsRegistry, true);
        CountDownLatch release = new CountDownLatch(1);
        SseEmitter stuck = new SseEmitter(0L) {
            @Override
            public void send(SseEventBuilder builder) throws IOException {
                try {
                    release.await(); // a client whose TCP window is full: the write never returns
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        RecordingSseEmitter healthy = new RecordingSseEmitter(false);
        try {
            hub.subscribeWithEmitter(2001L, 0L, Set.of(), stuck);
            hub.subscribeWithEmitter(2001L, 0L, Set.of(), healthy);

            long deadline = System.currentTimeMillis() + 6_000;
            while (System.currentTimeMillis() < deadline && countStats(healthy) < 2) {
                Thread.sleep(100);
            }
            assertTrue(statsReads.get() >= 3, "stats ticker must survive the first exception");
            assertTrue(countStats(healthy) >= 2, "healthy client must keep receiving STATS while another is stuck");
        } finally {
            release.countDown();
            hub.shutdown();
        }
    }

    private static long countStats(RecordingSseEmitter emitter) {
        synchronized (emitter.sentPayloads) {
            return emitter.sentPayloads.stream().filter(p -> p.contains("STATS")).count();
        }
    }

    @Test
    void handlesConcurrentProducersAndExtractsChannelJobId() throws Exception {
        assertEquals(2001L, RedisJobChangePubSubListener.extractJobId("job:2001:pub"));
        assertEquals(99L, RedisJobChangePubSubListener.extractJobId("test:job:99:pub"));
        assertFalse(RedisJobChangePubSubListener.extractJobId("invalid") != null);

        repository.registerJob(2001L);
        RecordingSseEmitter client = new RecordingSseEmitter(false);
        streamHub.subscribeWithEmitter(2001L, 0L, Set.of(), client);

        int count = 20;
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch done = new CountDownLatch(count);
        for (int i = 1; i <= count; i++) {
            final int seq = i;
            pool.submit(() -> {
                try {
                    streamHub.broadcastRawEvent(2001L, "{\"seq\":" + seq + ",\"type\":\"TOP_CHANGED\",\"top\":[]}");
                } finally {
                    done.countDown();
                }
            });
        }
        assertTrue(done.await(5, TimeUnit.SECONDS));
        pool.shutdownNow();
        assertTrue(client.sentPayloads.size() >= 1);
    }

    private static final class RecordingSseEmitter extends SseEmitter {
        private final boolean failOnSend;
        private final List<String> sentPayloads = Collections.synchronizedList(new ArrayList<>());

        private RecordingSseEmitter(boolean failOnSend) {
            super(0L);
            this.failOnSend = failOnSend;
        }

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            if (failOnSend) {
                throw new IOException("Broken pipe");
            }
            StringBuilder sb = new StringBuilder();
            for (ResponseBodyEmitter.DataWithMediaType part : builder.build()) {
                sb.append(part.getData());
            }
            sentPayloads.add(sb.toString());
        }

        @Override
        public void send(Object object, MediaType mediaType) throws IOException {
            if (failOnSend) {
                throw new IOException("Broken pipe");
            }
            sentPayloads.add(String.valueOf(object));
        }
    }

    private static final class InMemoryChangeFeedRepository implements ChangeFeedRepository {
        private final ObjectMapper objectMapper;
        private final Set<Long> jobs = new HashSet<>();
        private final Map<Long, List<String>> changesByJob = new HashMap<>();
        private final Map<Long, JobStreamStats> statsByJob = new HashMap<>();

        private InMemoryChangeFeedRepository(ObjectMapper objectMapper) {
            this.objectMapper = objectMapper;
        }

        void registerJob(long jobId) {
            jobs.add(jobId);
        }

        void append(long jobId, String json) {
            changesByJob.computeIfAbsent(jobId, k -> new ArrayList<>()).add(json);
        }

        void setStats(long jobId, JobStreamStats stats) {
            statsByJob.put(jobId, stats);
        }

        @Override
        public boolean jobExists(long jobId) {
            return jobs.contains(jobId);
        }

        @Override
        public ChangeFeedResponse fetchChanges(long jobId, long afterSeq, int limit, Set<String> types) {
            return RedisChangeFeedRepository.sliceEvents(
                    jobId,
                    changesByJob.getOrDefault(jobId, List.of()),
                    afterSeq,
                    limit,
                    types,
                    objectMapper
            );
        }

        @Override
        public JobStreamStats readJobStreamStats(long jobId) {
            return statsByJob.getOrDefault(jobId, new JobStreamStats(0, 0, 0, 0.0));
        }
    }
}
