package com.loginguard.loginguard;

import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            Optional<SignupController> signup,
            @Value("${loginguard.session.max-age}") Duration maxAge) {
        if (signup.isPresent()) {
            http.headers(headers -> headers.addHeaderWriter(new StaticHeadersWriter("Signup-Enabled", "true")));
        }
        var account = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/account");
        var sessions = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/sessions");
        var revoke = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.DELETE, "/api/sessions/{handle}");
        var logoutRequest = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/logout");
        return http.authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/csrf")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/signup")
                        .anonymous()
                        .requestMatchers(HttpMethod.POST, "/api/login")
                        .permitAll()
                        .requestMatchers(account)
                        .authenticated()
                        .requestMatchers(sessions, revoke)
                        .authenticated()
                        .anyRequest()
                        .denyAll())
                .exceptionHandling(exceptions ->
                        exceptions.authenticationEntryPoint((request, response, failure) -> response.setStatus(
                                (account.matches(request) || sessions.matches(request) || revoke.matches(request)
                                                ? HttpStatus.UNAUTHORIZED
                                                : HttpStatus.FORBIDDEN)
                                        .value())))
                .formLogin(login -> login.loginPage("/api/login")
                        .loginProcessingUrl("/api/login")
                        .usernameParameter("email")
                        .successHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value()))
                        .failureHandler(
                                (request, response, failure) -> response.setStatus(HttpStatus.UNAUTHORIZED.value())))
                .sessionManagement(session -> session.sessionFixation(fixation -> fixation.changeSessionId()))
                .addFilterBefore(new AbsoluteSessionTimeoutFilter(maxAge), SecurityContextHolderFilter.class)
                .logout(logout -> logout.logoutRequestMatcher(logoutRequest)
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value())))
                .requestCache(AbstractHttpConfigurer::disable)
                .build();
    }

    @Bean
    UserDetailsService userDetailsService(JdbcClient jdbc) {
        return email -> jdbc.sql("SELECT email, password_hash FROM users WHERE email = :email")
                .param("email", email)
                .query((row, index) -> User.withUsername(row.getString("email"))
                        .password(row.getString("password_hash"))
                        .roles("USER")
                        .build())
                .optional()
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
