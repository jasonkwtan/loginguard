package com.loginguard.loginguard;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile(AdminService.ENABLED_PROFILES)
class AdminService {
    static final String ENABLED_PROFILES = "(lab-admin & !prod) | (prod & account-admin)";
    private static final Logger LOG = LoggerFactory.getLogger(AdminService.class);

    private final JdbcClient jdbc;
    private final SessionService sessions;
    private final UUID adminId;
    private final boolean production;

    AdminService(
            JdbcClient jdbc,
            SessionService sessions,
            Environment environment,
            @Value("${loginguard.admin.id}") UUID adminId) {
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.adminId = adminId;
        this.production = environment.matchesProfiles("prod");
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
        return jdbc.sql("SELECT id, email, disposable FROM users ORDER BY email")
                .query((row, index) -> {
                    var id = row.getObject("id", UUID.class);
                    return new AdminUser(
                            id, row.getString("email"), !isAdmin(id) && (production || row.getBoolean("disposable")));
                })
                .list();
    }

    Optional<List<SessionService.SessionView>> sessions(UUID id, HttpSession current) {
        return email(id).map(owner -> sessions.sessions(owner, current));
    }

    @Transactional
    boolean revoke(UUID id, String handle, HttpSession current) {
        var revoked = email(id)
                .filter(owner -> sessions.revoke(owner, handle, current))
                .isPresent();
        LOG.info("Account admin {} revocation target={} applied={}", adminId, id, revoked);
        return revoked;
    }

    @Transactional
    boolean delete(UUID id) {
        var deleted = jdbc.sql("""
                        DELETE FROM users WHERE id = :id AND id <> :admin AND (:production OR disposable)
                        """)
                        .param("id", id)
                        .param("admin", adminId)
                        .param("production", production)
                        .update()
                == 1;
        LOG.info("Account admin {} deletion target={} applied={}", adminId, id, deleted);
        return deleted;
    }

    private Optional<String> email(UUID id) {
        return jdbc.sql("SELECT email FROM users WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .optional();
    }
}
