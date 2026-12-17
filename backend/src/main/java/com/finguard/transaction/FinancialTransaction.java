package com.finguard.transaction;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "transactions")
public class FinancialTransaction {
    public enum Status { RECORDED, VOIDED }

    @Id
    private UUID id;
    private UUID accountId;
    private UUID beneficiaryId;
    private String location;
    private String statementDirection;
    private String statementDescription;
    private String statementReference;
    private String statementKey;
    // Decimal money values avoid floating-point rounding in persisted amounts.
    private BigDecimal amount;
    private String currency;
    private Instant occurredAt;
    @Enumerated(EnumType.STRING)
    private Status status;
    // JPA checks this version when updating a transaction entity.
    @Version
    private Long version;

    protected FinancialTransaction() {}

    FinancialTransaction(UUID accountId, BigDecimal amount, String currency, Instant occurredAt) {
        this.id = UUID.randomUUID();
        this.accountId = accountId;
        this.status = Status.RECORDED;
        update(amount, currency, occurredAt);
    }

    void update(BigDecimal amount, String currency, Instant occurredAt) {
        this.amount = amount;
        this.currency = currency;
        this.occurredAt = occurredAt;
    }

    void setContext(UUID beneficiaryId, String location) {
        this.beneficiaryId = beneficiaryId;
        this.location = location;
    }

    UUID beneficiaryId() { return beneficiaryId; }
    String location() { return location; }
    String statementDirection() { return statementDirection; }
    String statementDescription() { return statementDescription; }
    String statementReference() { return statementReference; }

    void setStatement(String direction, String description, String reference, String key) {
        statementDirection = direction;
        statementDescription = description;
        statementReference = reference;
        statementKey = key;
    }

    void voidTransaction() { status = Status.VOIDED; }
    UUID id() { return id; }
    UUID accountId() { return accountId; }
    BigDecimal amount() { return amount; }
    String currency() { return currency; }
    Instant occurredAt() { return occurredAt; }
    Status status() { return status; }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Represents a recorded or voided financial transaction.
//
// How the file fits into FinGuard
// JPA maps money, occurrence time, source account,
// beneficiary and location, and uses a version field to
// detect stale updates.
//
// Why the boundary exists
// Anomaly scoring and audit both depend on having a
// durable transaction record.
//
// Execution and data flow
// The entity represents the transaction identity,
// amount, currency, occurrence time and state, plus
// destination and location context. The embedded
// lifecycle rules support keeping records even when
// voided.
//
// Design reasoning and trade-offs
// Preserving the original payment record supports
// investigations and audit. Check repository locks,
// schema constraints and service rules before changing
// the entity lifecycle.
//
// First place to read
// JPA checks this version when updating a transaction
// entity.
//
// Second place to read
// Decimal money values avoid floating-point rounding in
// persisted amounts.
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


// What this does: Represents a recorded or voided financial transaction.
// How it works: JPA maps money, occurrence time, source account, beneficiary and location, and uses a version field to detect stale updates.

// Why this file is needed: Anomaly scoring and audit both depend on having a durable transaction record.

// Beginner explanation: This class describes a payment row, including the amount, time, account and status. A version field helps detect conflicting updates.
