package com.loginguard.loginguard;

interface LoginRateLimiter {
    // Zero admits the attempt. A positive result is the delay in whole retry seconds.
    long retryAfterSeconds(String key);
}
