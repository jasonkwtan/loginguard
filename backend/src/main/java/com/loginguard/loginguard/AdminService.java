package com.loginguard.loginguard;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile(AdminService.ENABLED_PROFILES)
class AdminService {
    static final String ENABLED_PROFILES = "account-admin";
    private static final Logger LOG = LoggerFactory.getLogger(AdminService.class);

    private final JdbcClient jdbc;
    private final SessionService sessions;
    private final UUID adminId;

    AdminService(JdbcClient jdbc, SessionService sessions, @Value("${loginguard.admin.id}") UUID adminId) {
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.adminId = adminId;
    }

    record AdminUser(UUID id, String email, boolean canDelete) {}

    boolean isAdmin(UUID id) {
        return adminId.equals(id);
    }

    boolean hasAccess(Authentication authentication) {
        return authentication.getAuthorities().stream()
                        .anyMatch(authority -> authority.getAuthority().equals("ROLE_ACCOUNT_ADMIN"))
                && email(adminId).filter(authentication.getName()::equals).isPresent();
    }

    List<AdminUser> users() {
        return jdbc.sql("SELECT id, email FROM users ORDER BY email")
                .query((row, index) -> {
                    var id = row.getObject("id", UUID.class);
                    return new AdminUser(id, row.getString("email"), !isAdmin(id));
                })
                .list();
    }

    Optional<AdminUser> user(UUID id) {
        return email(id).map(email -> new AdminUser(id, email, !isAdmin(id)));
    }

    Optional<List<SessionService.SessionView>> sessions(UUID id, HttpSession current) {
        return email(id).map(owner -> sessions.sessions(owner, current));
    }

    @Transactional
    Optional<String> revoke(UUID id, String handle) {
        var revoked = lockAccount(id).flatMap(owner -> sessions.revoke(owner, handle));
        LOG.info("Account admin {} revocation target={} applied={}", adminId, id, revoked.isPresent());
        return revoked;
    }

    @Transactional
    boolean revokeAll(UUID id) {
        var owner = lockAccount(id);
        if (owner.isEmpty()) return false;
        var revoked = sessions.revokeAll(owner.get());
        LOG.info("Account admin {} revoked all sessions target={} count={}", adminId, id, revoked);
        return true;
    }

    @Transactional
    boolean delete(UUID id) {
        var deleted = jdbc.sql("""
                        DELETE FROM users WHERE id = :id AND id <> :admin
                        """).param("id", id).param("admin", adminId).update() == 1;
        LOG.info("Account admin {} deletion target={} applied={}", adminId, id, deleted);
        return deleted;
    }

    private Optional<String> lockAccount(UUID id) {
        // Keep the target UUID tied to this email until the session delete commits.
        return jdbc.sql("SELECT email FROM users WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(String.class)
                .optional();
    }

    private Optional<String> email(UUID id) {
        return jdbc.sql("SELECT email FROM users WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .optional();
    }
}
