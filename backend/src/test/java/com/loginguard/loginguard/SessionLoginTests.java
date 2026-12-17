package com.loginguard.loginguard;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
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

    @BeforeEach
    void createUser() {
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
            for (var password : List.of("short", " ".repeat(15), "é".repeat(37))) {
                assertThat(send(client, register(cookie, email, password).header("X-CSRF-TOKEN", token))
                                .statusCode())
                        .isEqualTo(400);
            }
            assertThat(send(client, register(cookie, "invalid", PASSWORD).header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(400);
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

    private HttpCookie signIn(HttpClient client, String address) throws Exception {
        var csrf = send(client, request("/api/csrf").GET());
        var response =
                send(client, login(sessionCookie(csrf), address, PASSWORD).header("X-CSRF-TOKEN", csrfToken(csrf)));
        assertThat(response.statusCode()).isEqualTo(204);
        return sessionCookie(response);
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
                issuedSessionIds.add(new String(Base64.getDecoder().decode(cookie.getValue()), StandardCharsets.UTF_8));
            }
        }
        return response;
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
