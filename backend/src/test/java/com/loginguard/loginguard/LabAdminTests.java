package com.loginguard.loginguard;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "loginguard.admin.id=fa1e2000-0000-4000-8000-000000000001")
@ActiveProfiles("lab-admin")
class LabAdminTests {
    private static final UUID ADMIN_ID = UUID.fromString("fa1e2000-0000-4000-8000-000000000001");
    private static final String PASSWORD = "isolated lab test password";
    private static final String USERS = "/api/admin/users";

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

    @Test
    void appliesRoleOwnerCsrfAndDeletionBoundaries() throws Exception {
        var targetId = UUID.randomUUID();
        var ordinaryId = UUID.randomUUID();
        var admin = createUser(ADMIN_ID, false);
        var production = environment.matchesProfiles("prod");
        var target = createUser(targetId, !production);
        var ordinary = createUser(ordinaryId, false);
        var targetPath = USERS + "/" + targetId;
        try (var client = HttpClient.newHttpClient()) {
            assertThat(send(client, USERS, null).statusCode()).isEqualTo(401);
            assertThat(send(client, "/api/account", null).statusCode()).isEqualTo(401);
            var ordinaryCookie = signIn(client, ordinary);
            var targetCookie = signIn(client, target);
            var otherTargetCookie = signIn(client, target);
            var adminCookie = signIn(client, admin);
            assertThat(send(client, USERS, ordinaryCookie).statusCode()).isEqualTo(403);
            assertThat(delete(client, targetPath, ordinaryCookie).statusCode()).isEqualTo(403);
            var directory = send(client, USERS, adminCookie);
            assertThat(directory.statusCode()).isEqualTo(200);
            assertThat(directory.body()).contains(target, ordinary, admin);
            assertThat(delete(client, USERS + "/" + ADMIN_ID, adminCookie).statusCode())
                    .isEqualTo(404);
            assertThat(client.send(
                                    request(targetPath, adminCookie).DELETE().build(),
                                    HttpResponse.BodyHandlers.ofString())
                            .statusCode())
                    .isEqualTo(403);

            var list = send(client, targetPath + "/sessions", adminCookie);
            assertThat(list.statusCode()).isEqualTo(200);
            var entries = json.readTree(list.body());
            assertThat(entries.size()).isEqualTo(2);
            var handle = entries.get(0).get("handle").stringValue();
            var sessionPath = targetPath + "/sessions/" + handle;
            assertThat(delete(client, sessionPath, ordinaryCookie).statusCode()).isEqualTo(403);
            assertThat(client.send(
                                    request(sessionPath, adminCookie).DELETE().build(),
                                    HttpResponse.BodyHandlers.ofString())
                            .statusCode())
                    .isEqualTo(403);
            assertThat(delete(client, USERS + "/" + ordinaryId + "/sessions/" + handle, adminCookie)
                            .statusCode())
                    .isEqualTo(404);
            assertThat(delete(client, sessionPath, adminCookie).statusCode()).isEqualTo(204);
            assertThat(new int[] {
                        send(client, "/api/account", targetCookie).statusCode(),
                        send(client, "/api/account", otherTargetCookie).statusCode()
                    })
                    .containsExactlyInAnyOrder(200, 401);
            if (!production) {
                assertThat(delete(client, USERS + "/" + ordinaryId, adminCookie).statusCode())
                        .isEqualTo(404);
            }
            var additionalTargetCookie = signIn(client, target);
            assertThat(delete(client, targetPath, adminCookie).statusCode()).isEqualTo(204);
            assertThat(send(client, "/api/account", targetCookie).statusCode()).isEqualTo(401);
            assertThat(send(client, "/api/account", otherTargetCookie).statusCode())
                    .isEqualTo(401);
            assertThat(send(client, "/api/account", ordinaryCookie).statusCode())
                    .isEqualTo(200);
            assertThat(send(client, "/api/account", additionalTargetCookie).statusCode())
                    .isEqualTo(401);
            assertThat(login(client, target).statusCode()).isEqualTo(401);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id = ?", Integer.class, targetId))
                    .isZero();
            assertThat(jdbc.queryForObject(
                            "SELECT COUNT(*) FROM spring_session WHERE principal_name = ?", Integer.class, target))
                    .isZero();
        } finally {
            for (var email : new String[] {admin, target, ordinary}) {
                jdbc.update("DELETE FROM spring_session WHERE principal_name = ?", email);
                jdbc.update("DELETE FROM users WHERE email = ?", email);
            }
        }
    }

    private String createUser(UUID id, boolean disposable) {
        var email = id + "@lab-admin.example.test";
        jdbc.update(
                "INSERT INTO users (id, email, password_hash, disposable) VALUES (?, ?, ?, ?)",
                id,
                email,
                passwords.encode(PASSWORD),
                disposable);
        return email;
    }

    private HttpRequest.Builder request(String path, String cookie) {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (cookie != null) request.header("Cookie", cookie);
        return request;
    }

    private HttpResponse<String> send(HttpClient client, String path, String cookie) throws Exception {
        return client.send(request(path, cookie).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> delete(HttpClient client, String path, String cookie) throws Exception {
        var csrf = send(client, "/api/csrf", cookie);
        return client.send(
                withCsrf(request(path, cookie), csrf).DELETE().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder withCsrf(HttpRequest.Builder request, HttpResponse<String> csrf) {
        var data = json.readTree(csrf.body());
        return request.header(
                data.get("headerName").stringValue(), data.get("token").stringValue());
    }

    private HttpResponse<String> login(HttpClient client, String email) throws Exception {
        var csrf = send(client, "/api/csrf", null);
        var form = "email=" + email + "&password=isolated+lab+test+password";
        return client.send(
                withCsrf(request("/api/login", cookie(csrf)), csrf)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(form))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private String signIn(HttpClient client, String email) throws Exception {
        var response = login(client, email);
        assertThat(response.statusCode()).isEqualTo(204);
        return cookie(response);
    }

    private String cookie(HttpResponse<String> response) {
        return response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
    }
}
