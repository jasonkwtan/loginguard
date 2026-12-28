package com.loginguard.loginguard;

import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

final class TokenBucketLoginLimiter implements LoginRateLimiter {
    private final Clock clock;
    private final int refillCreditsPerMillis;
    private final int maxKeys;
    private final long windowMillis;
    private final long creditsPerToken;
    private final long capacityCredits;
    private final Map<String, Bucket> buckets = new HashMap<>();
    private final TreeSet<Bucket> byFullTime =
            new TreeSet<>(Comparator.comparingLong(Bucket::fullAt).thenComparing(Bucket::key));

    TokenBucketLoginLimiter(Clock clock, int attemptsPerWindow, Duration window, int maxKeys) {
        windowMillis = window.toMillis();
        // Scale each token by the period in milliseconds to keep fractional refills exact.
        creditsPerToken = windowMillis;
        capacityCredits = capacityCredits(attemptsPerWindow, windowMillis);
        if (maxKeys < 1) {
            throw new IllegalArgumentException("Login rate limit requires positive key capacity");
        }
        this.clock = clock;
        this.refillCreditsPerMillis = attemptsPerWindow;
        this.maxKeys = maxKeys;
    }

    static long capacityCredits(int attemptsPerWindow, long windowMillis) {
        // Lua doubles represent all integers through 2^53. Capped refill products and
        // balances fit in 2^52, leaving another 2^52 ms for the epoch timestamp
        // when adding up to one period to compute fullAt and the Redis idle expiry.
        if (attemptsPerWindow < 1 || windowMillis < 1 || windowMillis > (1L << 52) / attemptsPerWindow) {
            throw new IllegalArgumentException("Invalid token-bucket attempts or refill period");
        }
        return attemptsPerWindow * windowMillis;
    }

    @Override
    public synchronized long retryAfterSeconds(String key) {
        long now = clock.millis();
        while (!byFullTime.isEmpty() && byFullTime.first().fullAt() <= now) {
            buckets.remove(byFullTime.pollFirst().key());
        }

        var bucket = buckets.get(key);
        long credits = capacityCredits;
        long chargedAt = now;
        if (bucket == null) {
            if (buckets.size() == maxKeys) {
                return Math.ceilDiv(byFullTime.first().fullAt() - now, 1000L);
            }
        } else {
            chargedAt = Math.max(now, bucket.chargedAt());
            long elapsed = Math.min(windowMillis, chargedAt - bucket.chargedAt());
            credits = bucket.credits() + Math.min(capacityCredits - bucket.credits(), elapsed * refillCreditsPerMillis);
            if (credits < creditsPerToken) {
                long waitMillis = chargedAt - now + Math.ceilDiv(creditsPerToken - credits, refillCreditsPerMillis);
                return Math.ceilDiv(waitMillis, 1000L);
            }
            byFullTime.remove(bucket);
        }

        long remaining = credits - creditsPerToken;
        long fullAt = chargedAt + Math.ceilDiv(capacityCredits - remaining, refillCreditsPerMillis);
        var updated = new Bucket(key, remaining, chargedAt, fullAt);
        buckets.put(key, updated);
        byFullTime.add(updated);
        return 0;
    }

    private record Bucket(String key, long credits, long chargedAt, long fullAt) {}
}
