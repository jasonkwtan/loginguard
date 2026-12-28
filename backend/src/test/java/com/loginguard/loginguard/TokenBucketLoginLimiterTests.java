package com.loginguard.loginguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class TokenBucketLoginLimiterTests {
    @Test
    void rollbackDoesNotRefillBeforeTheOriginalChargeTime() {
        var clock = mock(Clock.class);
        when(clock.millis()).thenReturn(10_000L, 8_000L, 7_999L, 10_000L, 14_999L, 15_000L);
        var limiter = new TokenBucketLoginLimiter(clock, 2, Duration.ofSeconds(10), 1);

        assertThat(limiter.retryAfterSeconds("a")).isZero();
        assertThat(limiter.retryAfterSeconds("a")).isZero();
        assertThat(limiter.retryAfterSeconds("a")).isEqualTo(8);
        assertThat(limiter.retryAfterSeconds("a")).isEqualTo(5);
        assertThat(limiter.retryAfterSeconds("a")).isEqualTo(1);
        assertThat(limiter.retryAfterSeconds("a")).isZero();
    }

    @Test
    void capacityIsCheckedBeforeMultiplication() {
        assertThat(TokenBucketLoginLimiter.capacityCredits(2, 1L << 51)).isEqualTo(1L << 52);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TokenBucketLoginLimiter.capacityCredits(2, (1L << 51) + 1));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TokenBucketLoginLimiter.capacityCredits(2, Long.MAX_VALUE));
    }

    @Test
    void admitsABurstAndRetainsFractionalCreditAcrossRefills() {
        var clock = mock(Clock.class);
        var limiter = new TokenBucketLoginLimiter(clock, 3, Duration.ofSeconds(10), 2);
        String email = "first@example.test";

        when(clock.millis()).thenReturn(9_000L);
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.retryAfterSeconds(email)).isZero();
        }
        assertThat(limiter.retryAfterSeconds(email)).isEqualTo(4);
        assertThat(limiter.retryAfterSeconds("second@example.test")).isZero();

        when(clock.millis()).thenReturn(10_000L);
        assertThat(limiter.retryAfterSeconds(email)).isEqualTo(3);
        when(clock.millis()).thenReturn(12_333L);
        assertThat(limiter.retryAfterSeconds(email)).isEqualTo(1);
        when(clock.millis()).thenReturn(12_334L);
        assertThat(limiter.retryAfterSeconds(email)).isZero();
        when(clock.millis()).thenReturn(15_667L);
        assertThat(limiter.retryAfterSeconds(email)).isZero();
    }

    @Test
    void releasesCapacityWhenABucketFullyRefills() {
        var clock = mock(Clock.class);
        var limiter = new TokenBucketLoginLimiter(clock, 3, Duration.ofSeconds(12), 1);

        when(clock.millis()).thenReturn(10_000L);
        assertThat(limiter.retryAfterSeconds("first@example.test")).isZero();
        assertThat(limiter.retryAfterSeconds("second@example.test")).isEqualTo(4);
        when(clock.millis()).thenReturn(13_999L);
        assertThat(limiter.retryAfterSeconds("second@example.test")).isEqualTo(1);
        when(clock.millis()).thenReturn(14_000L);
        assertThat(limiter.retryAfterSeconds("second@example.test")).isZero();
    }
}
