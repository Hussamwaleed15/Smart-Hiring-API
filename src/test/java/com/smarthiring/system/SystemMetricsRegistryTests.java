package com.smarthiring.system;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class SystemMetricsRegistryTests {

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        private MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        private void advance(Duration duration) {
            current.updateAndGet(time -> time.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    @Test
    void computesQueueLagThroughputAndUptimeAccurately() {
        var clock = new MutableClock(Instant.parse("2026-12-16T00:00:00Z"));
        var registry = new SystemMetricsRegistry(clock);

        registry.recordApplicationReceived(50);
        registry.recordApplicationScored(30);
        clock.advance(Duration.ofMillis(5000));

        SystemStatsResponse snapshot = registry.snapshot(2);
        assertThat(snapshot.queueLag()).isEqualTo(20);
        assertThat(snapshot.uptimeSec()).isEqualTo(5.0);
        assertThat(snapshot.applicationsPerSec()).isEqualTo(10.0);
        assertThat(snapshot.scoredPerSec()).isEqualTo(6.0);
        assertThat(snapshot.jobs()).isEqualTo(2);

        registry.recordApplicationScored(30);
        assertThat(registry.snapshot(2).queueLag()).isEqualTo(0);
    }

    @Test
    void sseClientCountNeverDropsBelowZero() {
        var clock = new MutableClock(Instant.parse("2026-12-16T00:00:00Z"));
        var registry = new SystemMetricsRegistry(clock);

        registry.decrementSseClients();
        assertThat(registry.snapshot(0).sseClients()).isEqualTo(0);

        registry.incrementSseClients();
        registry.decrementSseClients();
        assertThat(registry.snapshot(0).sseClients()).isEqualTo(0);
    }

    @Test
    void requestMetricsFilterCountsOnlyApiV1Requests() throws Exception {
        var clock = new MutableClock(Instant.parse("2026-12-16T00:00:00Z"));
        var registry = new SystemMetricsRegistry(clock);
        var filter = new RequestMetricsFilter(registry);

        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/jobs"), new MockHttpServletResponse(), new MockFilterChain());
        filter.doFilter(new MockHttpServletRequest("GET", "/dashboard/2001"), new MockHttpServletResponse(), new MockFilterChain());

        assertThat(registry.snapshot(0).requests()).isEqualTo(1);
    }
}
