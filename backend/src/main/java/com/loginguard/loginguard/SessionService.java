package com.loginguard.loginguard;

import jakarta.servlet.http.HttpSession;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
class SessionService {
    private final JdbcClient jdbc;
    private final Duration maxAge;

    SessionService(JdbcClient jdbc, @Value("${loginguard.session.max-age}") Duration maxAge) {
        this.jdbc = jdbc;
        this.maxAge = maxAge;
    }

    record SessionView(String handle, Instant createdAt, Instant lastAccessedAt, boolean current) {}

    List<SessionView> sessions(String owner, HttpSession current) {
        var now = Instant.now();
        return jdbc.sql("""
                        SELECT primary_id, session_id, creation_time, last_access_time
                        FROM spring_session
                        WHERE principal_name = :owner AND expiry_time > :now AND creation_time > :cutoff
                        ORDER BY creation_time DESC
                        """)
                .param("owner", owner)
                .param("now", now.toEpochMilli())
                .param("cutoff", now.minus(maxAge).toEpochMilli())
                .query((row, index) -> new SessionView(
                        row.getString("primary_id"),
                        Instant.ofEpochMilli(row.getLong("creation_time")),
                        Instant.ofEpochMilli(row.getLong("last_access_time")),
                        current != null && current.getId().equals(row.getString("session_id"))))
                .list();
    }

    boolean revoke(String owner, String handle, HttpSession current) {
        var now = Instant.now();
        // The display handle is the JDBC primary key. The session credential never leaves the server.
        var deleted = jdbc.sql("""
                        DELETE FROM spring_session
                        WHERE primary_id = :handle AND principal_name = :owner
                          AND expiry_time > :now AND creation_time > :cutoff
                        RETURNING session_id
                        """)
                .param("handle", handle)
                .param("owner", owner)
                .param("now", now.toEpochMilli())
                .param("cutoff", now.minus(maxAge).toEpochMilli())
                .query(String.class)
                .optional();
        if (deleted.isEmpty()) {
            return false;
        }
        if (current != null && current.getId().equals(deleted.get())) {
            current.invalidate();
        }
        return true;
    }
}
