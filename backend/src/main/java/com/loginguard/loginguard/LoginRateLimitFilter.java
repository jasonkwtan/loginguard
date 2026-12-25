package com.loginguard.loginguard;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

final class LoginRateLimitFilter extends OncePerRequestFilter {
    // PostgreSQL permits 254 Unicode characters, each taking up to two UTF-16 code units.
    private static final int MAX_EMAIL_LENGTH = 508;

    private final PathPatternRequestMatcher login;
    private final String usernameParameter;
    private final LoginRateLimiter limiter;

    LoginRateLimitFilter(PathPatternRequestMatcher login, String usernameParameter, LoginRateLimiter limiter) {
        this.login = login;
        this.usernameParameter = usernameParameter;
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !login.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var submitted = request.getParameter(usernameParameter);
        // Match Spring form login's case-sensitive, trimmed username and bound the stored key size.
        var email = submitted == null ? "" : submitted.trim();
        long retryAfter;
        try {
            retryAfter = limiter.retryAfterSeconds(email.length() <= MAX_EMAIL_LENGTH ? email : "");
        } catch (DataAccessException failure) {
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            return;
        }
        if (retryAfter > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            return;
        }
        chain.doFilter(request, response);
    }
}
