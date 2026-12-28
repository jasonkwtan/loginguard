package com.loginguard.loginguard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class LoginRateLimiterConcurrencyTests {
    @ParameterizedTest
    @EnumSource(LoginRateLimiter.Algorithm.class)
    void concurrentAttemptsShareOneAllowanceForTheSameKey(LoginRateLimiter.Algorithm algorithm) throws Exception {
        var clock = Clock.fixed(Instant.parse("2026-12-25T00:00:57Z"), ZoneOffset.UTC);
        LoginRateLimiter limiter = switch (algorithm) {
            case FIXED_WINDOW -> new FixedWindowLoginLimiter(clock, 3, Duration.ofMinutes(1), 2);
            case TOKEN_BUCKET -> new TokenBucketLoginLimiter(clock, 3, Duration.ofSeconds(9), 2);
        };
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
}
