package com.loginguard.loginguard;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile(AdminService.ENABLED_PROFILES)
@RequestMapping("/api/admin/users")
class AdminController {
    private final AdminService admin;

    AdminController(AdminService admin) {
        this.admin = admin;
    }

    @GetMapping
    List<AdminService.AdminUser> users() {
        return admin.users();
    }

    @GetMapping("/{id}")
    ResponseEntity<AdminService.AdminUser> user(@PathVariable UUID id) {
        return ResponseEntity.of(admin.user(id));
    }

    @GetMapping("/{id}/sessions")
    ResponseEntity<List<SessionService.SessionView>> sessions(@PathVariable UUID id, HttpServletRequest request) {
        return ResponseEntity.of(admin.sessions(id, request.getSession(false)));
    }

    @DeleteMapping("/{id}/sessions")
    ResponseEntity<Void> revokeAll(@PathVariable UUID id, HttpServletRequest request) {
        var current = request.getSession(false);
        var applied = admin.revokeAll(id);
        if (applied && admin.isAdmin(id) && current != null) current.invalidate();
        return result(applied);
    }

    @DeleteMapping("/{id}/sessions/{handle}")
    ResponseEntity<Void> revoke(@PathVariable UUID id, @PathVariable String handle, HttpServletRequest request) {
        var current = request.getSession(false);
        var deleted = admin.revoke(id, handle);
        // Spring Session invalidation must run after the JDBC revocation commits.
        if (current != null && deleted.filter(current.getId()::equals).isPresent()) current.invalidate();
        return result(deleted.isPresent());
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        return result(admin.delete(id));
    }

    private ResponseEntity<Void> result(boolean applied) {
        return applied
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }
}
