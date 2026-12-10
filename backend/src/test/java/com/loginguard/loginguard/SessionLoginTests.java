package com.loginguard.loginguard;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SessionLoginTests {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordEncoder passwords;

    @Autowired
    private JsonMapper json;

    @Test
    void requiresCsrfAndRotatesTheSessionBeforeGrantingAccountAccess() throws Exception {
        var email = UUID.randomUUID() + "@example.test";
        var password = "session-integration-password";
        jdbc.update(
                "INSERT INTO users (id, email, password_hash) VALUES (?, ?, ?)",
                UUID.randomUUID(),
                email,
                passwords.encode(password));

        try (var client = HttpClient.newHttpClient()) {
            assertThat(send(client, request("/api/account").GET()).statusCode()).isEqualTo(401);

            var csrf = send(client, request("/api/csrf").GET());
            assertThat(csrf.statusCode()).isEqualTo(200);
            var anonymousCookie = sessionCookie(csrf);
            var token = json.readTree(csrf.body()).get("token").stringValue();
            assertThat(anonymousCookie.isHttpOnly()).isTrue();
            assertThat(csrf.headers().firstValue("Set-Cookie"))
                    .hasValueSatisfying(value -> assertThat(value).contains("SameSite=Lax"));

            assertThat(send(client, login(anonymousCookie, email, password)).statusCode())
                    .isEqualTo(403);
            assertThat(send(client, login(anonymousCookie, email, "incorrect").header("X-CSRF-TOKEN", token))
                            .statusCode())
                    .isEqualTo(401);

            var login = send(client, login(anonymousCookie, email, password).header("X-CSRF-TOKEN", token));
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
        } finally {
            jdbc.update("DELETE FROM spring_session WHERE principal_name = ?", email);
            jdbc.update("DELETE FROM users WHERE email = ?", email);
        }
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
    }

    private HttpRequest.Builder login(HttpCookie cookie, String email, String password) {
        return request("/api/login")
                .header("Cookie", cookie.toString())
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("email=" + email + "&password=" + password));
    }

    private static HttpResponse<String> send(HttpClient client, HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpCookie sessionCookie(HttpResponse<String> response) {
        return HttpCookie.parse(response.headers().firstValue("Set-Cookie").orElseThrow())
                .getFirst();
    }
}
