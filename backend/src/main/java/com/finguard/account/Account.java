package com.finguard.account;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

// This mapping is validated against the table defined by Flyway.
@Entity
@Table(name = "accounts")
public class Account {
    public static final String BANK_NUMBER = "[0-9]{6,34}";
    @Id
    private UUID id;
    // The owner UUID is a stored reference; this entity does not fetch the user object.
    private UUID ownerId;
    private String bankAccountNumber;
    private Instant createdAt;

    protected Account() {}

    Account(UUID ownerId, String bankAccountNumber) {
        this.id = UUID.randomUUID();
        this.ownerId = ownerId;
        this.bankAccountNumber = bankAccountNumber;
        this.createdAt = Instant.now();
    }

    public UUID id() { return id; }
    UUID ownerId() { return ownerId; }
    String bankAccountNumber() { return bankAccountNumber; }
    void linkBankNumber(String number) { bankAccountNumber = number; }
    Instant createdAt() { return createdAt; }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Represents an account and its owner in the database.
//
// How the file fits into FinGuard
// JPA maps account identifiers, the owning user ID and
// the creation timestamp to an account row.
//
// Why the boundary exists
// Transactions need a persistent account to identify
// which account sent or received money.
//
// Execution and data flow
// The account entity maps its UUID, owner UUID and
// creation timestamp. The constructor assigns an
// identifier in Java. The protected no-argument
// constructor is available to JPA when materializing
// rows.
//
// Design reasoning and trade-offs
// Account identity links payment history and beneficiary
// relationships. Adding a persisted field needs a
// compatible schema migration as well as the Java
// mapping.
//
// First place to read
// This mapping is validated against the table defined by
// Flyway.
//
// Second place to read
// The owner UUID is a stored reference; this entity does
// not fetch the user object.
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


// What this does: Represents an account and its owner in the database.
// How it works: JPA maps account identifiers, the owning user ID and the creation timestamp to an account row.

// Why this file is needed: Transactions need a persistent account to identify which account sent or received money.

// Beginner explanation: This Java class describes an account record. PostgreSQL saves who owns it and when it was created.
