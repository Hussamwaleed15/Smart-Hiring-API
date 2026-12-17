package com.smarthiring.ranking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smarthiring.system.SystemMetricsRegistry;
import jakarta.annotation.PreDestroy;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class JobSseStreamHub {

    public static final int REPLAY_BATCH_LIMIT = 10_000;
    public static final long HEARTBEAT_INTERVAL_SECONDS = 15L;
    public static final long STATS_INTERVAL_SECONDS = 1L;
    /** A client that falls this many events behind is disconnected (it can resume with Last-Event-ID). */
    public static final int MAX_PENDING_EVENTS_PER_CLIENT = 1_000;
    static final int DELIVERY_THREADS = 8;
    private static final Logger log = LoggerFactory.getLogger(JobSseStreamHub.class);

    private final ChangeFeedRepository changeFeedRepository;
    private final ObjectMapper objectMapper;
    private final SystemMetricsRegistry metricsRegistry;
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<ClientSubscription>> subscribers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler;
    /**
     * Socket writes never happen on the scheduler or on the Redis listener thread: each client has its own queue that
     * is drained here. Previously the single scheduler thread wrote to every client synchronously, so one client that
     * stopped reading blocked STATS and heartbeats for everybody (observed in E2E: no STATS at all after a while).
     * In tests (no background tasks) delivery stays synchronous on the calling thread.
     */
    private final Executor deliveryExecutor;
    private final ExecutorService ownedDeliveryPool;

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
            AtomicInteger threadNo = new AtomicInteger();
            this.ownedDeliveryPool = Executors.newFixedThreadPool(DELIVERY_THREADS, runnable -> {
                Thread thread = new Thread(runnable, "smart-hiring-sse-delivery-" + threadNo.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });
            this.deliveryExecutor = ownedDeliveryPool;
            // A periodic task that throws is silently cancelled by ScheduledExecutorService; never let that happen.
            this.scheduler.scheduleAtFixedRate(
                    () -> runSafely("heartbeat", this::sendHeartbeats),
                    HEARTBEAT_INTERVAL_SECONDS,
                    HEARTBEAT_INTERVAL_SECONDS,
                    TimeUnit.SECONDS
            );
            this.scheduler.scheduleAtFixedRate(
                    () -> runSafely("stats tick", this::sendStatsTick),
                    STATS_INTERVAL_SECONDS,
                    STATS_INTERVAL_SECONDS,
                    TimeUnit.SECONDS
            );
        } else {
            this.ownedDeliveryPool = null;
            this.deliveryExecutor = Runnable::run;
        }
    }

    private static void runSafely(String name, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            log.warn("SSE {} failed; will retry on the next tick", name, e);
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
                enqueue(subscription, SseEmitter.event().comment("ping"));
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
                enqueue(subscription, SseEmitter.event()
                        .name("STATS")
                        .data(payload, MediaType.APPLICATION_JSON));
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
        SseEmitter.SseEventBuilder builder = SseEmitter.event()
                .name(type)
                .data(rawJson, MediaType.APPLICATION_JSON);
        if (seq > 0L) {
            builder.id(String.valueOf(seq));
        }
        enqueue(subscription, builder);
    }

    private void enqueue(ClientSubscription subscription, SseEmitter.SseEventBuilder builder) {
        if (subscription.closed.get()) {
            return;
        }
        if (subscription.pendingCount.incrementAndGet() > MAX_PENDING_EVENTS_PER_CLIENT) {
            log.info("SSE client for job {} is not reading; disconnecting it", subscription.jobId);
            removeSubscription(subscription);
            try {
                subscription.emitter.complete();
            } catch (RuntimeException ignored) {
                // already gone
            }
            return;
        }
        subscription.pending.add(builder);
        scheduleDrain(subscription);
    }

    private void scheduleDrain(ClientSubscription subscription) {
        if (!subscription.draining.compareAndSet(false, true)) {
            return;
        }
        try {
            deliveryExecutor.execute(() -> drain(subscription));
        } catch (RuntimeException rejected) {
            subscription.draining.set(false);
            removeSubscription(subscription);
        }
    }

    private void drain(ClientSubscription subscription) {
        try {
            SseEmitter.SseEventBuilder next;
            while ((next = subscription.pending.poll()) != null) {
                subscription.pendingCount.decrementAndGet();
                try {
                    subscription.send(next);
                } catch (IOException | RuntimeException e) {
                    removeSubscription(subscription);
                    subscription.pending.clear();
                    return;
                }
            }
        } finally {
            subscription.draining.set(false);
        }
        if (!subscription.pending.isEmpty() && !subscription.closed.get()) {
            scheduleDrain(subscription);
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
        if (ownedDeliveryPool != null) {
            ownedDeliveryPool.shutdownNow();
        }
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
        private final ConcurrentLinkedQueue<SseEmitter.SseEventBuilder> pending = new ConcurrentLinkedQueue<>();
        private final AtomicInteger pendingCount = new AtomicInteger();
        private final AtomicBoolean draining = new AtomicBoolean(false);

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
