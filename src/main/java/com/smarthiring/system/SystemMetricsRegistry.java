package com.smarthiring.system;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public final class SystemMetricsRegistry {
    private static final int RATE_WINDOW_SECONDS = 10;

    private final Clock clock;
    private final Instant startedAt;
    private final LongAdder applicationsReceived = new LongAdder();
    private final LongAdder applicationsScored = new LongAdder();
    private final LongAdder applicationsDuplicate = new LongAdder();
    private final LongAdder applicationsRejected = new LongAdder();
    private final LongAdder applicationsFailed = new LongAdder();
    private final LongAdder requests = new LongAdder();
    private final AtomicLong sseClients = new AtomicLong();
    private final AtomicLong jobs = new AtomicLong();
    private final RollingRateCounter receivedRate;
    private final RollingRateCounter scoredRate;

    public SystemMetricsRegistry(Clock clock) {
        this.clock = clock;
        this.startedAt = clock.instant();
        this.receivedRate = new RollingRateCounter(RATE_WINDOW_SECONDS);
        this.scoredRate = new RollingRateCounter(RATE_WINDOW_SECONDS);
    }

    public void recordRequest() {
        requests.increment();
    }

    public void recordApplicationReceived() {
        recordApplicationReceived(1L);
    }

    public void recordApplicationReceived(long count) {
        if (count <= 0) {
            return;
        }
        applicationsReceived.add(count);
        receivedRate.add(clock.instant().getEpochSecond(), count);
    }

    public void recordApplicationScored() {
        recordApplicationScored(1L);
    }

    public void recordApplicationScored(long count) {
        if (count <= 0) {
            return;
        }
        applicationsScored.add(count);
        scoredRate.add(clock.instant().getEpochSecond(), count);
    }

    public void recordApplicationDuplicate() {
        applicationsDuplicate.increment();
    }

    public void recordApplicationRejected() {
        applicationsRejected.increment();
    }

    public void recordApplicationFailed() {
        applicationsFailed.increment();
    }

    public void incrementSseClients() {
        sseClients.incrementAndGet();
    }

    public void decrementSseClients() {
        sseClients.updateAndGet(current -> Math.max(0L, current - 1L));
    }

    public void setJobsCount(long count) {
        jobs.set(Math.max(0L, count));
    }

    public void incrementJobs() {
        jobs.incrementAndGet();
    }

    public void decrementJobs() {
        jobs.updateAndGet(current -> Math.max(0L, current - 1L));
    }

    public long jobsCount() {
        return jobs.get();
    }

    public SystemStatsResponse snapshot(long resolvedJobsCount) {
        Instant now = clock.instant();
        long epochSecond = now.getEpochSecond();
        long received = applicationsReceived.sum();
        long scored = applicationsScored.sum();
        long lag = Math.max(0L, received - scored);
        long elapsedMillis = Math.max(0L, Duration.between(startedAt, now).toMillis());
        double uptimeSeconds = roundOneDecimal(elapsedMillis / 1000.0);
        double effectiveWindow = Math.max(1.0, Math.min(RATE_WINDOW_SECONDS, Math.max(1.0, elapsedMillis / 1000.0)));
        double appsPerSec = roundOneDecimal(receivedRate.sumRecent(epochSecond) / effectiveWindow);
        double scoredPerSec = roundOneDecimal(scoredRate.sumRecent(epochSecond) / effectiveWindow);

        return new SystemStatsResponse(
                received,
                scored,
                applicationsDuplicate.sum(),
                applicationsRejected.sum(),
                applicationsFailed.sum(),
                lag,
                appsPerSec,
                scoredPerSec,
                requests.sum(),
                Math.max(0L, resolvedJobsCount),
                sseClients.get(),
                uptimeSeconds
        );
    }

    private static double roundOneDecimal(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private static final class RollingRateCounter {
        private final int windowSeconds;
        private final long[] bucketEpochSeconds;
        private final long[] bucketCounts;

        private RollingRateCounter(int windowSeconds) {
            this.windowSeconds = windowSeconds;
            this.bucketEpochSeconds = new long[windowSeconds];
            this.bucketCounts = new long[windowSeconds];
        }

        private synchronized void add(long epochSecond, long delta) {
            int slot = (int) Math.floorMod(epochSecond, windowSeconds);
            if (bucketEpochSeconds[slot] != epochSecond) {
                bucketEpochSeconds[slot] = epochSecond;
                bucketCounts[slot] = 0L;
            }
            bucketCounts[slot] += delta;
        }

        private synchronized long sumRecent(long nowEpochSecond) {
            long minEpochSecond = nowEpochSecond - windowSeconds + 1L;
            long sum = 0L;
            for (int i = 0; i < windowSeconds; i++) {
                if (bucketEpochSeconds[i] >= minEpochSecond && bucketEpochSeconds[i] <= nowEpochSecond) {
                    sum += bucketCounts[i];
                }
            }
            return sum;
        }
    }
}
