package com.finguard.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

// Authentication depends on this persistence interface rather than a handwritten query.
public interface UserRepository extends JpaRepository<AppUser, UUID> {
    // Spring Data derives the lookup from the mapped email property.
    Optional<AppUser> findByEmail(String email);
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Looks up and persists application users.
//
// How the file fits into FinGuard
// Spring Data JPA implements UUID-based entity
// operations and derives the email lookup from the
// repository method name.
//
// Why the boundary exists
// Authentication needs to locate an account by email and
// persist user changes.
//
// Execution and data flow
// The repository supports CRUD operations over AppUser
// and looks up a user by email. Its result can represent
// a missing account, which the authentication service
// must handle.
//
// Design reasoning and trade-offs
// The repository returns persisted data. Password
// verification and disclosure rules belong to the
// authentication service and HTTP layer.
//
// First place to read
// Spring Data derives the lookup from the mapped email
// property.
//
// Second place to read
// Authentication depends on this persistence interface
// rather than a handwritten query.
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


// What this does: Looks up and persists application users.
// How it works: Spring Data JPA implements UUID-based entity operations and derives the email lookup from the repository method name.

// Why this file is needed: Authentication needs to locate an account by email and persist user changes.

// Beginner explanation: This interface gives the service methods to find and save users. Spring Data implements the database work behind those methods.
