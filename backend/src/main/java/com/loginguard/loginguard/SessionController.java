package com.loginguard.loginguard;

import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SessionController {

    private final JdbcClient jdbc;
    private final Duration maxAge;

    SessionController(JdbcClient jdbc, @Value("${loginguard.session.max-age}") Duration maxAge) {
        this.jdbc = jdbc;
        this.maxAge = maxAge;
    }

    record SessionView(String handle, Instant createdAt, Instant lastAccessedAt, boolean current) {}

    @GetMapping("/api/sessions")
    List<SessionView> sessions(Principal principal, HttpServletRequest request) {
        var current = request.getSession(false);
        var now = Instant.now();
        return jdbc.sql("""
                        SELECT primary_id, session_id, creation_time, last_access_time
                        FROM spring_session
                        WHERE principal_name = :owner AND expiry_time > :now AND creation_time > :cutoff
                        ORDER BY creation_time DESC
                        """)
                .param("owner", principal.getName())
                .param("now", now.toEpochMilli())
                .param("cutoff", now.minus(maxAge).toEpochMilli())
                .query((row, index) -> new SessionView(
                        row.getString("primary_id"),
                        Instant.ofEpochMilli(row.getLong("creation_time")),
                        Instant.ofEpochMilli(row.getLong("last_access_time")),
                        current != null && current.getId().equals(row.getString("session_id"))))
                .list();
    }

    @DeleteMapping("/api/sessions/{handle}")
    ResponseEntity<Void> revoke(@PathVariable String handle, Principal principal, HttpServletRequest request) {
        var now = Instant.now();
        // The display handle is the JDBC primary key. The session credential never leaves the server.
        var deleted = jdbc.sql("""
                        DELETE FROM spring_session
                        WHERE primary_id = :handle AND principal_name = :owner
                          AND expiry_time > :now AND creation_time > :cutoff
                        RETURNING session_id
                        """)
                .param("handle", handle)
                .param("owner", principal.getName())
                .param("now", now.toEpochMilli())
                .param("cutoff", now.minus(maxAge).toEpochMilli())
                .query(String.class)
                .optional();
        if (deleted.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        var current = request.getSession(false);
        if (current != null && current.getId().equals(deleted.get())) {
            current.invalidate();
        }
        return ResponseEntity.noContent().build();
    }
}
