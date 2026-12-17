package com.finguard.auth;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class AuthService {
    private final UserRepository users;
    // Use the configured encoder for password hashes and verification.
    private final PasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final String dummyHash;

    AuthService(UserRepository users, PasswordEncoder passwords, JwtEncoder jwt) {
        this.users = users;
        this.passwords = passwords;
        this.jwt = jwt;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    AppUser register(String email, String password, AppUser.Role role) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password exceeds 72 UTF-8 bytes");
        }
        return users.save(new AppUser(normalize(email), passwords.encode(password), role));
    }

    String login(String email, String password) {
        AppUser user = users.findByEmail(normalize(email)).orElse(null);
        String hash = user == null ? dummyHash : user.passwordHash();
        if (password.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(password, hash) || user == null || user.role() == AppUser.Role.DISABLED) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
        return issueToken(user.id(), user.email(), user.role().name());
    }

    private String issueToken(UUID id, String email, String role) {
        Instant now = Instant.now();
        // The token claims identify the user and role during later requests.
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER)
            .subject(id.toString()).issuedAt(now).expiresAt(now.plusSeconds(900))
            .claim("email", email).claim("roles", List.of(role)).build();
        return jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue();
    }

    @Bean
    ApplicationRunner initializeAdmin(
            @Value("${finguard.admin-email}") String email,
            @Value("${finguard.admin-password}") String password) {
        return args -> {
            if (email.isBlank() && password.isEmpty()) {
                return;
            }
            if (email.isBlank() || email.length() > 254 || !email.contains("@") || password.length() < 12) {
                throw new IllegalArgumentException("Set ADMIN_EMAIL and ADMIN_PASSWORD (12 or more characters)");
            }
            var existing = users.findByEmail(normalize(email));
            if (existing.isEmpty()) {
                register(email, password, AppUser.Role.ADMIN);
            } else if (existing.get().role() != AppUser.Role.ADMIN) {
                throw new IllegalStateException("Configured bootstrap email belongs to a non-admin user");
            }
        };
    }

    private String normalize(String email) {
        return email.toLowerCase(Locale.ROOT);
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Manages user provisioning and issues API tokens.
//
// How the file fits into FinGuard
// It normalizes email addresses, encodes and checks
// passwords, and signs short-lived JWTs with the user
// identity and role.
//
// Why the boundary exists
// Credential checks and token creation need a common
// implementation.
//
// Execution and data flow
// Authentication looks up the stored user, checks the
// submitted password against the saved hash and signs a
// JWT for successful login. Registration and optional
// bootstrap create identities through the same
// persistence layer.
//
// Design reasoning and trade-offs
// Treat hashes and signing keys as secrets with
// different purposes. A signed token can be verified on
// subsequent requests without a server-side HTTP
// session.
//
// First place to read
// Use the configured encoder for password hashes and
// verification.
//
// Second place to read
// The token claims identify the user and role during
// later requests.
//
// Trace the caller and dependencies
// Follow the constructor dependencies to locate the
// boundary between this class and Spring-managed
// collaborators.
//
// Check the contract before editing
// Compare the Java type or method contract with its
// callers, the relevant SQL schema, and the tests before
// changing it.
//
// Verify the behavior
// For a service change, verify both the successful path
// and the first boundary where invalid input, a missing
// record, or an infrastructure failure stops processing.
//
// Before extending the implementation
// Use an existing caller or test as a concrete example.
// Track where each value changes representation, where
// errors surface, and which component owns the resulting
// state.
//


// What this does: Manages user provisioning and issues API tokens.
// How it works: It normalizes email addresses, encodes and checks passwords, and signs short-lived JWTs with the user identity and role.

// Why this file is needed: Credential checks and token creation need a common implementation.

// Beginner explanation: The service checks a password against its stored hash and creates a signed token for a valid user. It also sets up the first administrator when configured.
