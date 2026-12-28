package com.loginguard.loginguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class FixedWindowLoginLimiterTests {

    @Test
    void rollbackKeepsTheOriginalBoundaryForCountsAndCapacity() {
        var clock = mock(Clock.class);
        when(clock.millis()).thenReturn(19_500L, 8_999L, 9_000L, 10_000L, 19_999L, 20_000L);
        var limiter = new FixedWindowLoginLimiter(clock, 1, Duration.ofSeconds(10), 1);

        assertThat(limiter.retryAfterSeconds("a")).isZero();
        assertThat(limiter.retryAfterSeconds("a")).isEqualTo(12);
        assertThat(limiter.retryAfterSeconds("b")).isEqualTo(11);
        assertThat(limiter.retryAfterSeconds("a")).isEqualTo(10);
        assertThat(limiter.retryAfterSeconds("a")).isEqualTo(1);
        assertThat(limiter.retryAfterSeconds("a")).isZero();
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
