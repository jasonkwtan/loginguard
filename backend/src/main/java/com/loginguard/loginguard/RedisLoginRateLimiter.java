package com.loginguard.loginguard;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

final class RedisLoginRateLimiter implements LoginRateLimiter {
    private static final String MAC_ALGORITHM = "HmacSHA256";
    private static final RedisScript<Long> FIXED_WINDOW =
            RedisScript.of(new ClassPathResource("redis/login-fixed-window.lua"), Long.class);
    private static final RedisScript<Long> TOKEN_BUCKET =
            RedisScript.of(new ClassPathResource("redis/login-token-bucket.lua"), Long.class);

    private final StringRedisTemplate redis;
    private final RedisScript<Long> script;
    private final List<String> keys;
    private final SecretKeySpec secretKey;
    private final String attempts;
    private final String windowMillis;
    private final String maxKeys;

    RedisLoginRateLimiter(
            StringRedisTemplate redis, Algorithm algorithm, String secret, int attempts, Duration window, int maxKeys) {
        long millis = window.toMillis();
        if (attempts < 1 || millis < 1 || maxKeys < 1) {
            throw new IllegalArgumentException("Login rate limit requires positive attempts, window and key capacity");
        }
        var secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.isBlank() || secretBytes.length < 32) {
            throw new IllegalArgumentException(
                    "Redis login rate limiting requires a shared secret of at least 32 bytes");
        }
        this.redis = redis;
        if (algorithm == Algorithm.TOKEN_BUCKET) {
            TokenBucketLoginLimiter.capacityCredits(attempts, millis);
            script = TOKEN_BUCKET;
            // Scope balances to their policy and keep both keys in one Redis Cluster hash slot.
            String prefix = "loginguard:login:{token-bucket:" + attempts + ":" + millis + ":" + maxKeys + "}";
            keys = List.of(prefix + ":state", prefix + ":expiry");
        } else {
            script = FIXED_WINDOW;
            keys = List.of("loginguard:login:fixed-window");
        }
        this.secretKey = new SecretKeySpec(secretBytes, MAC_ALGORITHM);
        this.attempts = Integer.toString(attempts);
        this.windowMillis = Long.toString(millis);
        this.maxKeys = Integer.toString(maxKeys);
    }

    @Override
    public long retryAfterSeconds(String key) {
        var retryMillis = redis.execute(script, keys, accountField(key), attempts, windowMillis, maxKeys);
        if (retryMillis == null || retryMillis < 0) {
            throw new DataAccessResourceFailureException("Redis returned no valid login rate-limit decision");
        }
        return Math.ceilDiv(retryMillis, 1000L);
    }

    private String accountField(String key) {
        try {
            var mac = Mac.getInstance(MAC_ALGORITHM);
            mac.init(secretKey);
            return HexFormat.of().formatHex(mac.doFinal(key.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Cannot derive the Redis login rate-limit field", failure);
        }
    }
}
