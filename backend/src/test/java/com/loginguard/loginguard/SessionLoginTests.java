package com.loginguard.loginguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"loginguard.session.max-age=8h", "spring.session.timeout=30m"})
class SessionLoginTests {

    private static final String PASSWORD = "session & login+test%";

    private final String email = UUID.randomUUID() + "+session@example.test";
    private final Set<String> issuedSessionIds = new HashSet<>();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwords;

    @Autowired
    private JsonMapper json;

    @Autowired
    private Environment environment;

    @Autowired
    private AccountRequestGate requestGate;

    @MockitoBean
    private Clock loginRateLimitClock;

    @BeforeEach
    void createUser() {
        when(loginRateLimitClock.millis())
                .thenReturn(Instant.parse("2026-12-25T00:00:58.500Z").toEpochMilli());
        jdbc.update(
                "INSERT INTO users (id, email, password_hash) VALUES (?, ?, ?)",
                UUID.randomUUID(),
                email,
                passwords.encode(PASSWORD));
    }

    @AfterEach
    void removeTestData() {
        for (var sessionId : issuedSessionIds) {
            jdbc.update("DELETE FROM spring_session WHERE session_id = ?", sessionId);
        }
        jdbc.update("DELETE FROM spring_session WHERE principal_name = ?", email);
        jdbc.update("DELETE FROM users WHERE email = ?", email);
    }

    @Test
    void throttledLoginRecoversAfterTheAdvertisedDelay() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var csrf = send(client, request("/api/csrf").GET());
            var cookie = sessionCookie(csrf);
            var token = csrfToken(csrf);
            assertThat(send(client, login(cookie, email, PASSWORD)).statusCode())
                    .isEqualTo(403);

            for (int attempt = 0; attempt < 5; attempt++) {
                assertThat(send(client, login(cookie, email, "incorrect").header("X-CSRF-TOKEN", token))
                                .statusCode())
                        .isEqualTo(401);
            }

            var throttled =
                    send(client, login(cookie, " " + email + " ", PASSWORD).header("X-CSRF-TOKEN", token));
            assertThat(throttled.statusCode()).isEqualTo(429);
            assertThat(throttled.headers().firstValue("Retry-After")).contains("12");
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", cookie.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(401);

            assertThat(send(
                                    client,
                                    login(cookie, email.replace("session", "Session"), PASSWORD)
                                            .header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(401);

            when(loginRateLimitClock.millis())
                    .thenReturn(Instant.parse("2026-12-25T00:01:00.500Z").toEpochMilli());
            var afterMinuteBoundary =
                    send(client, login(cookie, email, PASSWORD).header("X-CSRF-TOKEN", token));
            assertThat(afterMinuteBoundary.statusCode()).isEqualTo(429);
            assertThat(afterMinuteBoundary.headers().firstValue("Retry-After")).contains("10");

            when(loginRateLimitClock.millis())
                    .thenReturn(Instant.parse("2026-12-25T00:01:10.500Z").toEpochMilli());
            assertThat(send(client, login(cookie, " " + email + " ", PASSWORD).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(204);
        }
    }

    @Test
    void registrationRequiresCsrfAndPreservesExistingCredentials() throws Exception {
        jdbc.update("DELETE FROM users WHERE email = ?", email);
        try (var client = HttpClient.newHttpClient()) {
            var csrf = send(client, request("/api/csrf").GET());
            var cookie = sessionCookie(csrf);
            var token = csrfToken(csrf);
            var signup = register(cookie, email, PASSWORD);
            var account = send(client, request("/api/account").GET());
            if (environment.matchesProfiles("prod")) {
                assertThat(account.headers().firstValue("Signup-Enabled")).isEmpty();
                assertThat(send(client, signup.header("X-CSRF-TOKEN", token)).statusCode())
                        .isIn(403, 404);
                return;
            }
            assertThat(account.headers().firstValue("Signup-Enabled")).contains("true");
            assertThat(send(client, signup).statusCode()).isEqualTo(403);
            var created = send(client, signup.header("X-CSRF-TOKEN", token));
            assertThat(created.statusCode()).isEqualTo(204);
            var duplicate =
                    send(client, register(cookie, email, "different password").header("X-CSRF-TOKEN", token));
            assertThat(duplicate.statusCode()).isEqualTo(created.statusCode());
            assertThat(duplicate.body()).isEqualTo(created.body());
            assertThat(send(client, request("/api/account").header("Cookie", cookie.toString()))
                            .statusCode())
                    .isEqualTo(401);
            assertThat(send(client, login(cookie, email, PASSWORD).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(204);
        }
    }

    @Test
    void rejectsInvalidRegistrationFields() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(environment.matchesProfiles("prod"));
        try (var client = HttpClient.newHttpClient()) {
            var csrf = send(client, request("/api/csrf").GET());
            var cookie = sessionCookie(csrf);
            var token = csrfToken(csrf);
            for (var password : List.of("short", " ".repeat(15), "é".repeat(129))) {
                assertThat(send(client, register(cookie, email, password).header("X-CSRF-TOKEN", token))
                                .statusCode())
                        .isEqualTo(400);
            }
            assertThat(send(client, register(cookie, "invalid", PASSWORD).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(400);
        }
    }

    @Test
    void registersAndAuthenticatesLongArgon2idPasswords() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(environment.matchesProfiles("prod"));
        jdbc.update("DELETE FROM users WHERE email = ?", email);
        var password = "é".repeat(128);
        try (var client = HttpClient.newHttpClient()) {
            var csrf = send(client, request("/api/csrf").GET());
            var cookie = sessionCookie(csrf);
            var token = csrfToken(csrf);
            assertThat(send(client, register(cookie, email, password).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(204);
            var hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email);
            assertThat(hash).startsWith("{argon2}$argon2id$").contains("m=19456,t=2,p=1");
            // The previous encoder configuration can read these hashes when Bouncy Castle is installed.
            assertThat(PasswordEncoderFactories.createDelegatingPasswordEncoder()
                            .matches(password, hash))
                    .isTrue();
            assertThat(send(client, login(cookie, email, "é".repeat(127) + "x").header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(401);
            assertThat(send(client, login(cookie, email, password).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(204);
        }
    }

    @Test
    void authenticatesExistingBcryptCredentialsWithoutTruncation() throws Exception {
        var password = "a".repeat(72);
        var legacyHash =
                PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(password);
        assertThat(legacyHash).startsWith("{bcrypt}");
        jdbc.update("UPDATE users SET password_hash = ? WHERE email = ?", legacyHash, email);
        try (var client = HttpClient.newHttpClient()) {
            var csrf = send(client, request("/api/csrf").GET());
            var cookie = sessionCookie(csrf);
            var token = csrfToken(csrf);
            assertThat(send(client, login(cookie, email, password + "x").header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(401);
            assertThat(send(client, login(cookie, email, password).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(204);
        }
    }

    private HttpRequest.Builder register(HttpCookie cookie, String address, String password) {
        var body = "email=" + URLEncoder.encode(address, StandardCharsets.UTF_8) + "&password="
                + URLEncoder.encode(password, StandardCharsets.UTF_8);
        return request("/api/signup")
                .header("Cookie", cookie.toString())
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body));
    }

    @Test
    void listsAndRevokesOnlyTheOwnersSessions() throws Exception {
        var otherEmail = UUID.randomUUID() + "+other@example.test";
        jdbc.update(
                "INSERT INTO users (id, email, password_hash) VALUES (?, ?, ?)",
                UUID.randomUUID(),
                otherEmail,
                passwords.encode(PASSWORD));
        try (var client = HttpClient.newHttpClient()) {
            assertThat(send(client, request("/api/sessions").GET()).statusCode())
                    .isEqualTo(401);
            var first = signIn(client, email);
            var second = signIn(client, email);
            var other = signIn(client, otherEmail);
            var firstList = send(
                    client,
                    request("/api/sessions").header("Cookie", first.toString()).GET());
            assertThat(firstList.statusCode()).isEqualTo(200);
            var sessions = json.readTree(firstList.body());
            assertThat(sessions.size()).isEqualTo(2);
            assertThat(firstList.body())
                    .doesNotContain(
                            sessionId(first),
                            sessionId(second),
                            sessionId(other),
                            first.getValue(),
                            second.getValue(),
                            other.getValue());
            for (var session : sessions) {
                assertThat(session.size()).isEqualTo(4);
                assertThat(session.has("handle")
                                && session.has("createdAt")
                                && session.has("lastAccessedAt")
                                && session.has("current"))
                        .isTrue();
            }
            var firstHandle = sessions.get(0).get("handle").stringValue();
            var secondHandle = sessions.get(1).get("handle").stringValue();
            if (!sessions.get(0).get("current").asBoolean()) {
                var swap = firstHandle;
                firstHandle = secondHandle;
                secondHandle = swap;
            }
            var otherList = send(
                    client,
                    request("/api/sessions").header("Cookie", other.toString()).GET());
            var otherHandle =
                    json.readTree(otherList.body()).get(0).get("handle").stringValue();
            var csrf = send(
                    client,
                    request("/api/csrf").header("Cookie", first.toString()).GET());
            var token = csrfToken(csrf);
            assertThat(send(client, revoke(first, secondHandle)).statusCode()).isEqualTo(403);
            assertThat(send(client, revoke(first, otherHandle).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(404);
            assertThat(send(client, revoke(first, UUID.randomUUID().toString()).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(404);
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", other.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(200);
            assertThat(send(client, revoke(first, secondHandle).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(204);
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", second.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(401);
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", first.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(200);
            assertThat(send(client, revoke(first, firstHandle).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(204);
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", first.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(401);
        } finally {
            jdbc.update("DELETE FROM spring_session WHERE principal_name = ?", otherEmail);
            jdbc.update("DELETE FROM users WHERE email = ?", otherEmail);
        }
    }

    @Test
    void inFlightAccountRequestCannotRestoreRevokedSession() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var owner = signIn(client, email);
            var target = signIn(client, email);
            var handle = jdbc.queryForObject(
                    "SELECT primary_id FROM spring_session WHERE session_id = ?", String.class, sessionId(target));
            var csrf = send(
                    client,
                    request("/api/csrf").header("Cookie", owner.toString()).GET());
            var inFlight = client.sendAsync(
                    request("/api/account")
                            .header("Cookie", target.toString())
                            .header("X-Test-Hold-Account", "true")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            try {
                assertThat(requestGate.entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(send(client, revoke(owner, handle).header("X-CSRF-TOKEN", csrfToken(csrf)))
                                .statusCode())
                        .isEqualTo(204);
            } finally {
                requestGate.release.countDown();
            }
            // Authorization happened before revocation; the existing request may complete.
            assertThat(inFlight.get(5, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
            assertThat(jdbc.queryForObject(
                            "SELECT COUNT(*) FROM spring_session WHERE session_id = ?",
                            Integer.class,
                            sessionId(target)))
                    .isZero();
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", target.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(401);
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", owner.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(200);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class GateConfiguration implements WebMvcConfigurer {
        private final AccountRequestGate gate = new AccountRequestGate();

        @Bean
        AccountRequestGate accountRequestGate() {
            return gate;
        }

        @Override
        public void addInterceptors(InterceptorRegistry registry) {
            registry.addInterceptor(gate).addPathPatterns("/api/account");
        }
    }

    static final class AccountRequestGate implements HandlerInterceptor {
        private final CountDownLatch entered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
                throws InterruptedException {
            if ("true".equals(request.getHeader("X-Test-Hold-Account"))) {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting for session revocation");
                }
            }
            return true;
        }
    }

    private HttpCookie signIn(HttpClient client, String address) throws Exception {
        var csrf = send(client, request("/api/csrf").GET());
        var response =
                send(client, login(sessionCookie(csrf), address, PASSWORD).header("X-CSRF-TOKEN", csrfToken(csrf)));
        assertThat(response.statusCode()).isEqualTo(204);
        return sessionCookie(response);
    }

    @Test
    void labAdministrationIsUnavailableWithoutTheLabProfile() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var cookie = signIn(client, email);
            var path = "/api/lab/admin/users";
            assertThat(send(client, request(path).GET()).statusCode()).isEqualTo(403);
            assertThat(send(
                                    client,
                                    request(path)
                                            .header("Cookie", cookie.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(403);
        }
    }

    private HttpRequest.Builder revoke(HttpCookie cookie, String handle) {
        return request("/api/sessions/" + handle)
                .header("Cookie", cookie.toString())
                .DELETE();
    }

    @Test
    void requiresCsrfAndRotatesTheSessionBeforeGrantingAccountAccess() throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            assertThat(send(client, request("/api/account").GET()).statusCode()).isEqualTo(401);

            var csrf = send(client, request("/api/csrf").GET());
            assertThat(csrf.statusCode()).isEqualTo(200);
            var anonymousCookie = sessionCookie(csrf);
            var token = csrfToken(csrf);
            assertThat(anonymousCookie.isHttpOnly()).isTrue();
            assertThat(anonymousCookie.getSecure()).isEqualTo(environment.matchesProfiles("prod"));
            assertThat(csrf.headers().allValues("Set-Cookie"))
                    .anySatisfy(
                            header -> assertThat(header).startsWith("SESSION=").contains("SameSite=Lax"));

            assertThat(send(client, login(anonymousCookie, email, PASSWORD)).statusCode())
                    .isEqualTo(403);
            assertThat(send(client, login(anonymousCookie, email, PASSWORD).header("X-CSRF-TOKEN", "invalid-token"))
                            .statusCode())
                    .isEqualTo(403);

            var otherCsrf = send(client, request("/api/csrf").GET());
            assertThat(otherCsrf.statusCode()).isEqualTo(200);
            assertThat(sessionCookie(otherCsrf).getValue()).isNotEqualTo(anonymousCookie.getValue());
            var otherToken = csrfToken(otherCsrf);
            assertThat(send(client, login(anonymousCookie, email, PASSWORD).header("X-CSRF-TOKEN", otherToken))
                            .statusCode())
                    .isEqualTo(403);

            assertThat(send(client, login(anonymousCookie, email, "incorrect").header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(401);

            var login = send(client, login(anonymousCookie, email, PASSWORD).header("X-CSRF-TOKEN", token));
            assertThat(login.statusCode()).isEqualTo(204);
            var authenticatedCookie = sessionCookie(login);
            assertThat(authenticatedCookie.getValue()).isNotEqualTo(anonymousCookie.getValue());
            assertThat(jdbc.queryForObject(
                            "SELECT COUNT(*) FROM spring_session WHERE principal_name = ?", Integer.class, email))
                    .isEqualTo(1);

            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", anonymousCookie.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(401);
            var account = send(
                    client,
                    request("/api/account?email=other@example.test")
                            .header("Cookie", authenticatedCookie.toString())
                            .GET());
            assertThat(account.statusCode()).isEqualTo(200);
            assertThat(json.readTree(account.body()).get("email").stringValue()).isEqualTo(email);
            assertThat(send(
                                    client,
                                    request("/api/logout")
                                            .header("Cookie", authenticatedCookie.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(403);
            assertThat(send(client, logout(authenticatedCookie)).statusCode()).isEqualTo(403);
            assertThat(send(client, logout(authenticatedCookie).header("X-CSRF-TOKEN", otherToken))
                            .statusCode())
                    .isEqualTo(403);
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", authenticatedCookie.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(200);

            var freshCsrf = send(
                    client,
                    request("/api/csrf")
                            .header("Cookie", authenticatedCookie.toString())
                            .GET());
            assertThat(send(
                                    client,
                                    register(authenticatedCookie, email, PASSWORD)
                                            .header("X-CSRF-TOKEN", csrfToken(freshCsrf)))
                            .statusCode())
                    .isEqualTo(403);
            var logout = send(client, logout(authenticatedCookie).header("X-CSRF-TOKEN", csrfToken(freshCsrf)));
            assertThat(logout.statusCode()).isEqualTo(204);
            assertThat(sessionCookie(logout).getMaxAge()).isZero();
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", authenticatedCookie.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(401);
            assertThat(jdbc.queryForObject(
                            "SELECT COUNT(*) FROM spring_session WHERE principal_name = ?", Integer.class, email))
                    .isZero();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void expiredSessionsCannotReadTheAccount(boolean absoluteExpiry) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            var csrf = send(client, request("/api/csrf").GET());
            var login =
                    send(client, login(sessionCookie(csrf), email, PASSWORD).header("X-CSRF-TOKEN", csrfToken(csrf)));
            assertThat(login.statusCode()).isEqualTo(204);
            var cookie = sessionCookie(login);
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", cookie.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(200);

            var now = Instant.now();
            int updated = absoluteExpiry
                    ? jdbc.update(
                            "UPDATE spring_session SET creation_time = ? WHERE principal_name = ?",
                            now.minus(Duration.ofHours(8)).toEpochMilli(),
                            email)
                    : jdbc.update(
                            "UPDATE spring_session SET last_access_time = ?, expiry_time = ? WHERE principal_name = ?",
                            now.minus(Duration.ofMinutes(31)).toEpochMilli(),
                            now.minus(Duration.ofMinutes(1)).toEpochMilli(),
                            email);
            assertThat(updated).isEqualTo(1);
            assertThat(send(
                                    client,
                                    request("/api/account")
                                            .header("Cookie", cookie.toString())
                                            .GET())
                            .statusCode())
                    .isEqualTo(401);
            assertThat(jdbc.queryForObject(
                            "SELECT COUNT(*) FROM spring_session WHERE principal_name = ?", Integer.class, email))
                    .isZero();
        }
    }

    private String csrfToken(HttpResponse<String> response) {
        return json.readTree(response.body()).get("token").stringValue();
    }

    private HttpRequest.Builder logout(HttpCookie cookie) {
        return request("/api/logout").header("Cookie", cookie.toString()).POST(HttpRequest.BodyPublishers.noBody());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
    }

    private HttpRequest.Builder login(HttpCookie cookie, String email, String password) {
        var body = "email=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password="
                + URLEncoder.encode(password, StandardCharsets.UTF_8);
        return request("/api/login")
                .header("Cookie", cookie.toString())
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body));
    }

    private HttpResponse<String> send(HttpClient client, HttpRequest.Builder request) throws Exception {
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        for (var cookie : sessionCookies(response)) {
            if (!cookie.getValue().isEmpty()) {
                // Spring Session encodes the database session ID in the cookie.
                issuedSessionIds.add(sessionId(cookie));
            }
        }
        return response;
    }

    private static String sessionId(HttpCookie cookie) {
        return new String(Base64.getDecoder().decode(cookie.getValue()), StandardCharsets.UTF_8);
    }

    private static HttpCookie sessionCookie(HttpResponse<String> response) {
        return sessionCookies(response).getFirst();
    }

    private static List<HttpCookie> sessionCookies(HttpResponse<String> response) {
        return response.headers().allValues("Set-Cookie").stream()
                .flatMap(header -> HttpCookie.parse(header).stream())
                .filter(cookie -> cookie.getName().equals("SESSION"))
                .toList();
    }
}
