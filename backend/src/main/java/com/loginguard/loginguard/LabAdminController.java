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
@Profile("lab-admin & !prod")
@RequestMapping("/api/lab/admin/users")
class LabAdminController {
    private final LabAdminService admin;

    LabAdminController(LabAdminService admin) {
        this.admin = admin;
    }

    @GetMapping
    List<LabAdminService.LabUser> users() {
        return admin.users();
    }

    @GetMapping("/{id}/sessions")
    ResponseEntity<List<SessionService.SessionView>> sessions(@PathVariable UUID id, HttpServletRequest request) {
        return ResponseEntity.of(admin.sessions(id, request.getSession(false)));
    }

    @DeleteMapping("/{id}/sessions/{handle}")
    ResponseEntity<Void> revoke(@PathVariable UUID id, @PathVariable String handle, HttpServletRequest request) {
        return result(admin.revoke(id, handle, request.getSession(false)));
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
