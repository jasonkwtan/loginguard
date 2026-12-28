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
        return sessions.revoke(principal.getName(), handle, request.getSession(false))
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }
}
