package com.loginguard.loginguard;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

final class FixedWindowLoginLimiter implements LoginRateLimiter {
    private final Clock clock;
    private final int attempts;
    private final int maxKeys;
    private final long windowMillis;
    private final Map<String, Integer> counts = new HashMap<>();
    private long activeWindow;

    FixedWindowLoginLimiter(Clock clock, int attempts, Duration window, int maxKeys) {
        windowMillis = window.toMillis();
        if (attempts < 1 || windowMillis < 1 || maxKeys < 1) {
            throw new IllegalArgumentException("Login rate limit requires positive attempts, window and key capacity");
        }
        this.clock = clock;
        this.attempts = attempts;
        this.maxKeys = maxKeys;
    }

    @Override
    public synchronized long retryAfterSeconds(String key) {
        long now = clock.millis();
        long window = Math.floorDiv(now, windowMillis);
        if (window != activeWindow) {
            counts.clear();
            activeWindow = window;
        }

        var count = counts.get(key);
        if (count != null ? count >= attempts : counts.size() >= maxKeys) {
            return Math.ceilDiv(windowMillis - Math.floorMod(now, windowMillis), 1000L);
        }
        counts.put(key, count == null ? 1 : count + 1);
        return 0;
    }
}
