package com.loginguard.loginguard;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@Profile("local-demo & !prod")
@DependsOnDatabaseInitialization
class LocalDemoUser {

    @Autowired
    void provision(
            JdbcClient jdbc,
            PasswordEncoder passwords,
            @Value("${loginguard.demo.email}") String email,
            @Value("${loginguard.demo.password}") String password) {
        if (email.length() > 254 || !email.matches("[^\\s@]+@[^\\s@]+\\.test")) {
            throw new IllegalArgumentException("Demo email must be under 255 characters and use a .test domain");
        }
        if (password.isBlank() || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException(
                    "Demo password must have at least 12 characters and at most 72 UTF-8 bytes");
        }
        jdbc.sql(
                        "INSERT INTO users (id, email, password_hash) VALUES (:id, :email, :hash) ON CONFLICT (email) DO NOTHING")
                .param("id", UUID.randomUUID())
                .param("email", email)
                .param("hash", passwords.encode(password))
                .update();
    }
}
