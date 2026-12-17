package com.smarthiring.applications;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApplicationDecisionControllerTest {

    private InMemoryDecisionRepository repository;
    private CapturingChangePublisher publisher;
    private ApplicationDecisionService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        repository = new InMemoryDecisionRepository();
        publisher = new CapturingChangePublisher();
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-16T11:00:00Z"), ZoneOffset.UTC);
        service = new ApplicationDecisionService(repository, publisher, fixedClock);
        mockMvc = MockMvcBuilders.standaloneSetup(new ApplicationDecisionController(service, new ObjectMapper())).build();
    }

    @Test
    void updatesDecisionPersistsNoteAndEmitsDecisionChangedEvent() throws Exception {
        repository.register("run1-2001-000042", 2001L, ApplicationDecision.NEW);

        mockMvc.perform(patch("/api/v1/applications/run1-2001-000042/decision")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"SHORTLISTED\",\"note\":\"strong Kafka background\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("updated"))
                .andExpect(jsonPath("$.application_id").value("run1-2001-000042"))
                .andExpect(jsonPath("$.decision").value("SHORTLISTED"));

        assertEquals(ApplicationDecision.SHORTLISTED, repository.currentDecision("run1-2001-000042"));
        assertEquals("strong Kafka background", repository.currentNote("run1-2001-000042"));
        assertEquals(1, publisher.events.size());
        assertEquals("SHORTLISTED", publisher.events.get(0).decision().name());
        assertEquals(1L, publisher.events.get(0).seq());
    }

    @Test
    void allowsTransitionAcrossAllValidDecisions() throws Exception {
        repository.register("app-1", 2001L, ApplicationDecision.NEW);

        for (String next : List.of("shortlisted", "REJECTED", "HIRED", "NEW")) {
            mockMvc.perform(patch("/api/v1/applications/app-1/decision")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"decision\":\"" + next + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.decision").value(next.toUpperCase()));
        }

        assertEquals(4, publisher.events.size());
        assertEquals(4L, publisher.events.get(3).seq());
    }

    @Test
    void rejectsInvalidDecisionWith422() throws Exception {
        repository.register("app-1", 2001L, ApplicationDecision.NEW);

        mockMvc.perform(patch("/api/v1/applications/app-1/decision")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"MAYBE\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value("error"))
                .andExpect(jsonPath("$.code").value("INVALID_DECISION"));

        assertTrue(publisher.events.isEmpty());
    }

    @Test
    void returns404WhenApplicationMissing() throws Exception {
        mockMvc.perform(patch("/api/v1/applications/unknown-app/decision")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"HIRED\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("error"))
                .andExpect(jsonPath("$.code").value("APPLICATION_NOT_FOUND"));
    }

    @Test
    void handlesConcurrentDecisionUpdatesWithMonotonicSequences() throws Exception {
        repository.register("app-concurrent", 2001L, ApplicationDecision.NEW);
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UpdateDecisionResponse>> futures = new ArrayList<>();

        ApplicationDecision[] targets = {
                ApplicationDecision.SHORTLISTED,
                ApplicationDecision.REJECTED,
                ApplicationDecision.HIRED,
                ApplicationDecision.NEW
        };

        for (int i = 0; i < threads; i++) {
            ApplicationDecision target = targets[i % targets.length];
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return service.updateDecision("app-concurrent", new UpdateDecisionRequest(target.name(), "concurrent"));
            }));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<UpdateDecisionResponse> future : futures) {
            assertEquals("updated", future.get(5, TimeUnit.SECONDS).status());
        }
        pool.shutdownNow();

        assertEquals(threads, publisher.events.size());
    }

    @Test
    void usesTheSequenceReservedInTheSharedFeedCounter() throws Exception {
        repository.register("app-seq", 2001L, ApplicationDecision.NEW);
        publisher.nextReserved = 41L; // e.g. 40 scoring events already in the Redis feed

        mockMvc.perform(patch("/api/v1/applications/app-seq/decision")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"HIRED\"}"))
                .andExpect(status().isOk());

        assertEquals(41L, publisher.events.get(publisher.events.size() - 1).seq());
    }

    private static final class InMemoryDecisionRepository implements ApplicationDecisionRepository {
        private final Map<String, Long> jobIds = new ConcurrentHashMap<>();
        private final Map<String, ApplicationDecision> decisions = new ConcurrentHashMap<>();
        private final Map<String, String> notes = new ConcurrentHashMap<>();
        private final AtomicLong seq = new AtomicLong(0);

        void register(String appId, long jobId, ApplicationDecision initial) {
            jobIds.put(appId, jobId);
            decisions.put(appId, initial);
        }

        ApplicationDecision currentDecision(String appId) {
            return decisions.get(appId);
        }

        String currentNote(String appId) {
            return notes.get(appId);
        }

        @Override
        public synchronized Optional<DecisionTarget> updateDecision(String applicationId, ApplicationDecision decision, String note) {
            Long jobId = jobIds.get(applicationId);
            if (jobId == null) {
                return Optional.empty();
            }
            ApplicationDecision previous = decisions.put(applicationId, decision);
            if (note != null) {
                notes.put(applicationId, note);
            }
            return Optional.of(new DecisionTarget(applicationId, jobId, previous, decision));
        }

        @Override
        public long recordDecisionChange(long jobId, String applicationId, ApplicationDecision decision, Instant timestamp) {
            return seq.incrementAndGet();
        }

        @Override
        public long recordDecisionChange(long jobId, String applicationId, ApplicationDecision decision, Instant timestamp,
                                         Long reservedSeq) {
            return reservedSeq != null ? reservedSeq : seq.incrementAndGet();
        }
    }

    private static final class CapturingChangePublisher implements DecisionChangePublisher {
        private final List<PublishedEvent> events = Collections.synchronizedList(new ArrayList<>());
        private Long nextReserved;

        @Override
        public java.util.OptionalLong reserveSeq(long jobId) {
            return nextReserved == null ? java.util.OptionalLong.empty() : java.util.OptionalLong.of(nextReserved);
        }

        @Override
        public void syncDecisionAndPublish(
                long jobId,
                String applicationId,
                ApplicationDecision decision,
                long seq,
                Instant timestamp
        ) {
            events.add(new PublishedEvent(jobId, applicationId, decision, seq, timestamp));
        }
    }

    private record PublishedEvent(
            long jobId,
            String applicationId,
            ApplicationDecision decision,
            long seq,
            Instant timestamp
    ) {
    }
}
