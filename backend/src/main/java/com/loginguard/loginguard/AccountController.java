package com.loginguard.loginguard;

import java.util.Map;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AccountController {
    private final Optional<AdminService> accountAdmin;

    AccountController(Optional<AdminService> accountAdmin) {
        this.accountAdmin = accountAdmin;
    }

    @GetMapping("/api/csrf")
    CsrfToken csrf(CsrfToken token) {
        return token;
    }

    @GetMapping("/api/account")
    Map<String, Object> account(Authentication authentication) {
        if (accountAdmin.filter(admin -> admin.hasAccess(authentication)).isPresent()) {
            return Map.of("email", authentication.getName(), "accountAdmin", true);
        }
        return Map.of("email", authentication.getName());
    }
}
