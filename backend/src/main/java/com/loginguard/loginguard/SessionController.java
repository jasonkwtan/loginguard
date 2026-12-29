package com.loginguard.loginguard;

import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SessionController {
    private final SessionService sessions;

    SessionController(SessionService sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/api/sessions")
    List<SessionService.SessionView> sessions(Principal principal, HttpServletRequest request) {
        return sessions.sessions(principal.getName(), request.getSession(false));
    }

    @DeleteMapping("/api/sessions/{handle}")
    ResponseEntity<Void> revoke(@PathVariable String handle, Principal principal, HttpServletRequest request) {
        var deleted = sessions.revoke(principal.getName(), handle);
        var current = request.getSession(false);
        if (deleted.isEmpty()) return ResponseEntity.notFound().build();
        if (current != null && current.getId().equals(deleted.get())) current.invalidate();
        return ResponseEntity.noContent().build();
    }
}
