package com.loginguard.loginguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class FixedWindowLoginLimiterTests {

    @Test
    void concurrentAttemptsShareOneAllowanceForTheSameKey() throws Exception {
        var clock = Clock.fixed(Instant.parse("2026-12-25T00:00:57Z"), ZoneOffset.UTC);
        var limiter = new FixedWindowLoginLimiter(clock, 3, Duration.ofMinutes(1), 2);
        var start = new CountDownLatch(1);
        var results = new ArrayList<Future<Long>>();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 24; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return limiter.retryAfterSeconds("first@example.test");
                }));
            }
            start.countDown();

            var delays = new ArrayList<Long>();
            for (var result : results) {
                delays.add(result.get(5, TimeUnit.SECONDS));
            }
            assertThat(delays).containsOnly(0L, 3L);
            assertThat(delays).filteredOn(delay -> delay == 0).hasSize(3);
        }
        assertThat(limiter.retryAfterSeconds("second@example.test")).isZero();
    }

    @Test
    void capacityPreservesTrackedKeysAndRenewsAtTheBoundary() {
        var clock = mock(Clock.class);
        when(clock.millis()).thenReturn(19_500L);
        var limiter = new FixedWindowLoginLimiter(clock, 2, Duration.ofSeconds(10), 1);

        assertThat(limiter.retryAfterSeconds("first@example.test")).isZero();
        assertThat(limiter.retryAfterSeconds("second@example.test")).isEqualTo(1);
        assertThat(limiter.retryAfterSeconds("first@example.test")).isZero();
        assertThat(limiter.retryAfterSeconds("first@example.test")).isEqualTo(1);

        when(clock.millis()).thenReturn(20_000L);
        assertThat(limiter.retryAfterSeconds("second@example.test")).isZero();
    }
}
