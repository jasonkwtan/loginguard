package com.loginguard.loginguard;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("!prod")
class SignupController {
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;

    SignupController(JdbcClient jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    record Signup(@NotBlank @Email @Size(max = 254) String email, String password) {}

    @PostMapping(value = "/api/signup", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    ResponseEntity<Void> register(@Valid @ModelAttribute Signup signup, BindingResult validation) {
        var password = signup.password();
        if (validation.hasErrors()
                || password == null
                || password.isBlank()
                || password.codePointCount(0, password.length()) < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return ResponseEntity.badRequest().build();
        }
        jdbc.sql(
                        "INSERT INTO users (id, email, password_hash) VALUES (:id, :email, :hash) ON CONFLICT (email) DO NOTHING")
                .param("id", UUID.randomUUID())
                .param("email", signup.email())
                .param("hash", passwords.encode(signup.password()))
                .update();
        return ResponseEntity.noContent().build();
    }
}
