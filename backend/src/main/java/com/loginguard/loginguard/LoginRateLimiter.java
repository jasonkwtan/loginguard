package com.loginguard.loginguard;

interface LoginRateLimiter {
    enum Algorithm {
        FIXED_WINDOW,
        TOKEN_BUCKET
    }

    // Zero admits the attempt. A positive result is the delay in whole retry seconds.
    long retryAfterSeconds(String key);
}
