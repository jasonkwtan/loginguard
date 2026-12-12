package com.loginguard.loginguard;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import org.springframework.web.filter.OncePerRequestFilter;

final class AbsoluteSessionTimeoutFilter extends OncePerRequestFilter {

    private final Duration maxAge;

    AbsoluteSessionTimeoutFilter(Duration maxAge) {
        if (maxAge.isNegative() || maxAge.isZero()) {
            throw new IllegalArgumentException("Session max age must be positive");
        }
        this.maxAge = maxAge;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var session = request.getSession(false);
        if (session != null
                && !Instant.ofEpochMilli(session.getCreationTime()).plus(maxAge).isAfter(Instant.now())) {
            session.invalidate();
        }
        chain.doFilter(request, response);
    }
}
