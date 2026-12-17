package com.finguard.auth;

import jakarta.persistence.*;
import java.util.UUID;

// The user row provides the identity behind a signed access token.
@Entity
@Table(name = "app_users")
public class AppUser {
    public enum Role { ADMIN, OWNER, DISABLED }

    @Id
    private UUID id;
    private String email;
    private String passwordHash;
    // A string mapping keeps stored roles independent of Java enum order.
    @Enumerated(EnumType.STRING)
    private Role role;

    protected AppUser() {}

    AppUser(String email, String passwordHash, Role role) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    public UUID id() { return id; }
    public String email() { return email; }
    public String passwordHash() { return passwordHash; }
    public Role role() { return role; }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Represents an application user and their role.
//
// How the file fits into FinGuard
// JPA maps the email, encoded password and role to the
// user table, storing the role as text.
//
// Why the boundary exists
// Authentication needs a persistent identity, assigned
// role and password hash for each user.
//
// Execution and data flow
// The entity stores a UUID, email, password hash and
// enum role. This data is loaded by authentication code
// and used to build the principal exposed to the
// browser.
//
// Design reasoning and trade-offs
// Passwords are handled through a hash and must remain
// outside response DTOs. Renaming a stored role requires
// handling existing data and authority mappings.
//
// First place to read
// The user row provides the identity behind a signed
// access token.
//
// Second place to read
// A string mapping keeps stored roles independent of
// Java enum order.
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


// What this does: Represents an application user and their role.
// How it works: JPA maps the email, encoded password and role to the user table, storing the role as text.

// Why this file is needed: Authentication needs a persistent identity, assigned role and password hash for each user.

// Beginner explanation: This class describes a saved user. The stored password hash is checked during sign-in, and the role controls which actions that user can take.
