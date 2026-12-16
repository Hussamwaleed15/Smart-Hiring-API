package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.system.SystemMetricsRegistry;
import jakarta.annotation.PreDestroy;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class JobSseStreamHub {

    public static final int REPLAY_BATCH_LIMIT = 10_000;
    public static final long HEARTBEAT_INTERVAL_SECONDS = 15L;
    public static final long STATS_INTERVAL_SECONDS = 1L;

    private final ChangeFeedRepository changeFeedRepository;
    private final ObjectMapper objectMapper;
    private final SystemMetricsRegistry metricsRegistry;
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<ClientSubscription>> subscribers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler;

    public JobSseStreamHub(
            ChangeFeedRepository changeFeedRepository,
            ObjectMapper objectMapper,
            SystemMetricsRegistry metricsRegistry
    ) {
        this(changeFeedRepository, objectMapper, metricsRegistry, true);
    }

    public JobSseStreamHub(
            ChangeFeedRepository changeFeedRepository,
            ObjectMapper objectMapper,
            SystemMetricsRegistry metricsRegistry,
            boolean startBackgroundTasks
    ) {
        this.changeFeedRepository = Objects.requireNonNull(changeFeedRepository, "changeFeedRepository must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.metricsRegistry = metricsRegistry;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "smart-hiring-sse-hub");
            thread.setDaemon(true);
            return thread;
        });
        if (startBackgroundTasks) {
            this.scheduler.scheduleAtFixedRate(
                    this::sendHeartbeats,
                    HEARTBEAT_INTERVAL_SECONDS,
                    HEARTBEAT_INTERVAL_SECONDS,
                    TimeUnit.SECONDS
            );
            this.scheduler.scheduleAtFixedRate(
                    this::sendStatsTick,
                    STATS_INTERVAL_SECONDS,
                    STATS_INTERVAL_SECONDS,
                    TimeUnit.SECONDS
            );
        }
    }

    public SseEmitter subscribe(long jobId, long afterSeq, Set<String> types) {
        SseEmitter emitter = new SseEmitter(0L);
        return subscribeWithEmitter(jobId, afterSeq, types, emitter);
    }

    SseEmitter subscribeWithEmitter(long jobId, long afterSeq, Set<String> types, SseEmitter emitter) {
        Set<String> allowedTypes = types == null ? Set.of() : Set.copyOf(types);
        ClientSubscription subscription = new ClientSubscription(jobId, emitter, allowedTypes, afterSeq);

        CopyOnWriteArrayList<ClientSubscription> jobList = subscribers.computeIfAbsent(
                jobId,
                ignored -> new CopyOnWriteArrayList<>()
        );
        jobList.add(subscription);
        if (metricsRegistry != null) {
            metricsRegistry.incrementSseClients();
        }

        emitter.onCompletion(() -> removeSubscription(subscription));
        emitter.onTimeout(() -> {
            removeSubscription(subscription);
            emitter.complete();
        });
        emitter.onError(ex -> removeSubscription(subscription));

        replayMissedEvents(subscription, afterSeq);
        return emitter;
    }

    public void broadcastRawEvent(long jobId, String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return;
        }
        JsonNode event;
        try {
            event = objectMapper.readTree(rawJson);
        } catch (Exception e) {
            return;
        }
        broadcastEvent(jobId, event, rawJson);
    }

    public void broadcastEvent(long jobId, JsonNode event, String rawJson) {
        CopyOnWriteArrayList<ClientSubscription> jobList = subscribers.get(jobId);
        if (jobList == null || jobList.isEmpty()) {
            return;
        }
        for (ClientSubscription subscription : jobList) {
            deliverChangeEvent(subscription, event, rawJson);
        }
    }

    public void sendHeartbeats() {
        for (CopyOnWriteArrayList<ClientSubscription> jobList : subscribers.values()) {
            for (ClientSubscription subscription : jobList) {
                try {
                    subscription.send(SseEmitter.event().comment("ping"));
                } catch (IOException | IllegalStateException e) {
                    removeSubscription(subscription);
                }
            }
        }
    }

    public void sendStatsTick() {
        for (var entry : subscribers.entrySet()) {
            long jobId = entry.getKey();
            CopyOnWriteArrayList<ClientSubscription> jobList = entry.getValue();
            if (jobList.isEmpty()) {
                continue;
            }
            JobStreamStats stats = changeFeedRepository.readJobStreamStats(jobId);
            String payload;
            try {
                payload = objectMapper.writeValueAsString(stats);
            } catch (Exception e) {
                continue;
            }
            for (ClientSubscription subscription : jobList) {
                try {
                    subscription.send(SseEmitter.event()
                            .name("STATS")
                            .data(payload, MediaType.APPLICATION_JSON));
                } catch (IOException | IllegalStateException e) {
                    removeSubscription(subscription);
                }
            }
        }
    }

    public int activeSubscribers(long jobId) {
        CopyOnWriteArrayList<ClientSubscription> jobList = subscribers.get(jobId);
        return jobList == null ? 0 : jobList.size();
    }

    private void replayMissedEvents(ClientSubscription subscription, long afterSeq) {
        ChangeFeedResponse replay = changeFeedRepository.fetchChanges(
                subscription.jobId,
                afterSeq,
                REPLAY_BATCH_LIMIT,
                subscription.allowedTypes
        );
        for (JsonNode event : replay.changes()) {
            deliverChangeEvent(subscription, event, event.toString());
        }
    }

    private void deliverChangeEvent(ClientSubscription subscription, JsonNode event, String rawJson) {
        if (subscription.closed.get()) {
            return;
        }
        long seq = event.path("seq").asLong(0L);
        String type = event.path("type").asText("MESSAGE");
        if (!subscription.allowedTypes.isEmpty() && !subscription.allowedTypes.contains(type)) {
            subscription.advanceSeq(seq);
            return;
        }
        if (seq > 0L && !subscription.tryAdvanceSeq(seq)) {
            return;
        }
        try {
            SseEmitter.SseEventBuilder builder = SseEmitter.event()
                    .name(type)
                    .data(rawJson, MediaType.APPLICATION_JSON);
            if (seq > 0L) {
                builder.id(String.valueOf(seq));
            }
            subscription.send(builder);
        } catch (IOException | IllegalStateException e) {
            removeSubscription(subscription);
        }
    }

    private void removeSubscription(ClientSubscription subscription) {
        if (!subscription.closed.compareAndSet(false, true)) {
            return;
        }
        CopyOnWriteArrayList<ClientSubscription> jobList = subscribers.get(subscription.jobId);
        if (jobList != null) {
            jobList.remove(subscription);
            if (jobList.isEmpty()) {
                subscribers.remove(subscription.jobId, jobList);
            }
        }
        if (metricsRegistry != null) {
            metricsRegistry.decrementSseClients();
        }
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
        for (CopyOnWriteArrayList<ClientSubscription> jobList : subscribers.values()) {
            for (ClientSubscription subscription : jobList) {
                removeSubscription(subscription);
                try {
                    subscription.emitter.complete();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static final class ClientSubscription {
        private final long jobId;
        private final SseEmitter emitter;
        private final Set<String> allowedTypes;
        private final AtomicLong lastSentSeq;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private ClientSubscription(long jobId, SseEmitter emitter, Set<String> allowedTypes, long initialSeq) {
            this.jobId = jobId;
            this.emitter = emitter;
            this.allowedTypes = allowedTypes;
            this.lastSentSeq = new AtomicLong(initialSeq);
        }

        private synchronized void send(SseEmitter.SseEventBuilder builder) throws IOException {
            if (!closed.get()) {
                emitter.send(builder);
            }
        }

        private boolean tryAdvanceSeq(long seq) {
            while (true) {
                long current = lastSentSeq.get();
                if (seq <= current) {
                    return false;
                }
                if (lastSentSeq.compareAndSet(current, seq)) {
                    return true;
                }
            }
        }

        private void advanceSeq(long seq) {
            lastSentSeq.accumulateAndGet(seq, Math::max);
        }
    }
}
