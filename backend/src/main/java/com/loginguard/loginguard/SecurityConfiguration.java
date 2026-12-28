package com.loginguard.loginguard;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    private static final String LOGIN_PATH = "/api/login";
    private static final String LOGIN_USERNAME_PARAMETER = "email";

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            Optional<SignupController> signup,
            Optional<AdminService> accountAdmin,
            @Value("${loginguard.session.max-age}") Duration maxAge,
            LoginRateLimiter loginLimiter) {
        if (signup.isPresent()) {
            http.headers(headers -> headers.addHeaderWriter(new StaticHeadersWriter("Signup-Enabled", "true")));
        }
        var account = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/account");
        var sessions = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/sessions");
        var revoke = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.DELETE, "/api/sessions/{handle}");
        var loginRequest = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, LOGIN_PATH);
        var logoutRequest = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/logout");
        var admin = PathPatternRequestMatcher.withDefaults().matcher("/api/admin/**");
        return http.authorizeHttpRequests(authorize -> {
                    accountAdmin.ifPresent(service -> authorize
                            .requestMatchers(admin)
                            .access((authentication, context) ->
                                    new AuthorizationDecision(service.hasAccess(authentication.get()))));
                    authorize
                            .requestMatchers(HttpMethod.GET, "/api/health", "/api/csrf")
                            .permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/signup")
                            .anonymous()
                            .requestMatchers(loginRequest)
                            .permitAll()
                            .requestMatchers(account)
                            .authenticated()
                            .requestMatchers(sessions, revoke)
                            .authenticated()
                            .anyRequest()
                            .denyAll();
                })
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(
                        (request, response, failure) -> response.setStatus((account.matches(request)
                                                || sessions.matches(request)
                                                || revoke.matches(request)
                                                || (accountAdmin.isPresent() && admin.matches(request))
                                        ? HttpStatus.UNAUTHORIZED
                                        : HttpStatus.FORBIDDEN)
                                .value())))
                .formLogin(login -> login.loginPage(LOGIN_PATH)
                        .loginProcessingUrl(LOGIN_PATH)
                        .usernameParameter(LOGIN_USERNAME_PARAMETER)
                        .successHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value()))
                        .failureHandler(
                                (request, response, failure) -> response.setStatus(HttpStatus.UNAUTHORIZED.value())))
                .sessionManagement(session -> session.sessionFixation(fixation -> fixation.changeSessionId()))
                .addFilterBefore(new AbsoluteSessionTimeoutFilter(maxAge), SecurityContextHolderFilter.class)
                .addFilterBefore(
                        new LoginRateLimitFilter(loginRequest, LOGIN_USERNAME_PARAMETER, loginLimiter),
                        UsernamePasswordAuthenticationFilter.class)
                .logout(logout -> logout.logoutRequestMatcher(logoutRequest)
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value())))
                .requestCache(AbstractHttpConfigurer::disable)
                .build();
    }

    @Bean
    Clock loginRateLimitClock() {
        return Clock.systemUTC();
    }

    @Bean
    LoginRateLimiter loginRateLimiter(
            Clock loginRateLimitClock,
            StringRedisTemplate redis,
            @Value("${loginguard.login-rate-limit.store}") String store,
            @Value("${loginguard.login-rate-limit.algorithm}") String algorithm,
            @Value("${loginguard.login-rate-limit.redis-key-secret:}") String redisKeySecret,
            @Value("${loginguard.login-rate-limit.attempts}") int attempts,
            @Value("${loginguard.login-rate-limit.window}") Duration window,
            @Value("${loginguard.login-rate-limit.max-keys}") int maxKeys) {
        var policy = switch (algorithm) {
            case "fixed-window" -> LoginRateLimiter.Algorithm.FIXED_WINDOW;
            case "token-bucket" -> LoginRateLimiter.Algorithm.TOKEN_BUCKET;
            default ->
                throw new IllegalArgumentException("Login rate-limit algorithm must be token-bucket or fixed-window");
        };
        return switch (store) {
            case "memory" ->
                switch (policy) {
                    case FIXED_WINDOW -> new FixedWindowLoginLimiter(loginRateLimitClock, attempts, window, maxKeys);
                    case TOKEN_BUCKET -> new TokenBucketLoginLimiter(loginRateLimitClock, attempts, window, maxKeys);
                };
            case "redis" -> new RedisLoginRateLimiter(redis, policy, redisKeySecret, attempts, window, maxKeys);
            default -> throw new IllegalArgumentException("Login rate-limit store must be memory or redis");
        };
    }

    @Bean
    UserDetailsService userDetailsService(JdbcClient jdbc, Optional<AdminService> accountAdmin) {
        return email -> jdbc.sql("SELECT id, email, password_hash FROM users WHERE email = :email")
                .param("email", email)
                .query((row, index) -> {
                    var id = row.getObject("id", UUID.class);
                    return User.withUsername(row.getString("email"))
                            .password(row.getString("password_hash"))
                            .roles(
                                    accountAdmin
                                                    .filter(admin -> admin.isAdmin(id))
                                                    .isPresent()
                                            ? new String[] {"USER", "ACCOUNT_ADMIN"}
                                            : new String[] {"USER"})
                            .build();
                })
                .optional()
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        var argon2 = new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2);
        var bcrypt = new BCryptPasswordEncoder() {
            @Override
            protected boolean matchesNonNull(String rawPassword, String encodedPassword) {
                // Legacy bcrypt credentials never accepted more than 72 UTF-8 bytes at creation.
                return rawPassword.getBytes(StandardCharsets.UTF_8).length <= 72
                        && super.matchesNonNull(rawPassword, encodedPassword);
            }
        };
        return new DelegatingPasswordEncoder("argon2", Map.of("argon2", argon2, "bcrypt", bcrypt));
    }
}
