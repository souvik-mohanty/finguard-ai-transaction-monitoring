package com.finguard.transaction;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

interface TransactionRepository extends JpaRepository<FinancialTransaction, UUID>,
        JpaSpecificationExecutor<FinancialTransaction> {
    boolean existsByAccountIdAndStatementKey(UUID accountId, String statementKey);
    // A row lock serializes competing operations that need a consistent transaction state.
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select t from FinancialTransaction t where t.id=:id")
    java.util.Optional<FinancialTransaction> lockById(@org.springframework.data.repository.query.Param("id") UUID id);

    // The query checks whether scoring has already recorded a result for a transaction.
    @org.springframework.data.jpa.repository.Query(value="select exists(select 1 from anomaly_results where transaction_id=:id)", nativeQuery=true)
    boolean hasScore(@org.springframework.data.repository.query.Param("id") UUID id);
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Provides query and persistence access for
// transactions.
//
// How the file fits into FinGuard
// It supports filter specifications for reads, a
// pessimistic row lock for writes and a query to check
// whether a score already exists.
//
// Why the boundary exists
// Transaction operations need reusable queries and a row
// lock when competing updates must be serialized.
//
// Execution and data flow
// Spring Data supplies standard transaction access and
// query support. The repository also defines explicit
// queries for lock-sensitive reads and existing scores.
//
// Design reasoning and trade-offs
// Locks are scoped to the enclosing transaction and can
// add contention. Database uniqueness remains important
// for preventing duplicate persisted effects.
//
// First place to read
// A row lock serializes competing operations that need a
// consistent transaction state.
//
// Second place to read
// The query checks whether scoring has already recorded
// a result for a transaction.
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


// What this does: Provides query and persistence access for transactions.
// How it works: It supports filter specifications for reads, a pessimistic row lock for writes and a query to check whether a score already exists.

// Why this file is needed: Transaction operations need reusable queries and a row lock when competing updates must be serialized.

// Beginner explanation: This is the database interface for transaction records. A lock lets one request finish working on a selected row before a competing write proceeds.
