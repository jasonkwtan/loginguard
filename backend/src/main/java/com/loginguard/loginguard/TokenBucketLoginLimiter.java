package com.loginguard.loginguard;

import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

final class TokenBucketLoginLimiter implements LoginRateLimiter {
    private final Clock clock;
    private final int attempts;
    private final int maxKeys;
    private final long windowMillis;
    private final long capacity;
    private final Map<String, Bucket> buckets = new HashMap<>();
    private final TreeSet<Bucket> byFullTime =
            new TreeSet<>(Comparator.comparingLong(Bucket::fullAt).thenComparing(Bucket::key));

    TokenBucketLoginLimiter(Clock clock, int attempts, Duration window, int maxKeys) {
        windowMillis = window.toMillis();
        capacity = capacity(attempts, windowMillis);
        if (maxKeys < 1) {
            throw new IllegalArgumentException("Login rate limit requires positive key capacity");
        }
        this.clock = clock;
        this.attempts = attempts;
        this.maxKeys = maxKeys;
    }

    static long capacity(int attempts, long windowMillis) {
        // Keep integer credit arithmetic exact in both Java and Redis Lua.
        if (attempts < 1 || windowMillis < 1 || windowMillis > (1L << 52) / attempts) {
            throw new IllegalArgumentException("Invalid token-bucket attempts or refill period");
        }
        return attempts * windowMillis;
    }

    @Override
    public synchronized long retryAfterSeconds(String key) {
        long now = clock.millis();
        while (!byFullTime.isEmpty() && byFullTime.first().fullAt() <= now) {
            buckets.remove(byFullTime.pollFirst().key());
        }

        var bucket = buckets.get(key);
        long credits = capacity;
        long chargedAt = now;
        if (bucket == null) {
            if (buckets.size() == maxKeys) {
                return Math.ceilDiv(byFullTime.first().fullAt() - now, 1000L);
            }
        } else {
            chargedAt = Math.max(now, bucket.chargedAt());
            long elapsed = Math.min(windowMillis, chargedAt - bucket.chargedAt());
            credits = bucket.credits() + Math.min(capacity - bucket.credits(), elapsed * attempts);
            if (credits < windowMillis) {
                long waitMillis = chargedAt - now + Math.ceilDiv(windowMillis - credits, attempts);
                return Math.ceilDiv(waitMillis, 1000L);
            }
            byFullTime.remove(bucket);
        }

        // One token costs windowMillis credits, and each millisecond restores attempts credits.
        long remaining = credits - windowMillis;
        long fullAt = chargedAt + Math.ceilDiv(capacity - remaining, attempts);
        var updated = new Bucket(key, remaining, chargedAt, fullAt);
        buckets.put(key, updated);
        byFullTime.add(updated);
        return 0;
    }

    private record Bucket(String key, long credits, long chargedAt, long fullAt) {}
}
