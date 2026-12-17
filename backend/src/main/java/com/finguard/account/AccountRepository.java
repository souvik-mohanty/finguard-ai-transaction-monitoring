package com.finguard.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

// The type arguments tell Spring Data the entity and primary-key types.
// Spring Data supplies the implementation when it discovers this repository.
public interface AccountRepository extends JpaRepository<Account, UUID> {
    boolean existsByIdAndOwnerId(UUID id, UUID ownerId);
    Optional<Account> findByOwnerIdAndBankAccountNumber(UUID ownerId, String bankAccountNumber);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Optional<Account> findByIdAndOwnerId(UUID id, UUID ownerId);
    List<Account> findByOwnerIdOrderByCreatedAtDescIdDesc(UUID ownerId);
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Provides persistence operations for accounts.
//
// How the file fits into FinGuard
// Spring Data JPA supplies CRUD methods using the mapped
// Account entity and its UUID.
//
// Why the boundary exists
// Account queries need to share the app's persistence
// layer.
//
// Execution and data flow
// Standard CRUD operations work with Account entities
// and UUID keys. The service can check an ID or persist
// a record without defining SQL for basic operations.
//
// Design reasoning and trade-offs
// Repository methods participate in the caller's
// transaction when appropriate. This interface does not
// enforce access permissions or construct HTTP
// responses.
//
// First place to read
// The type arguments tell Spring Data the entity and
// primary-key types.
//
// Second place to read
// Spring Data supplies the implementation when it
// discovers this repository.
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


// What this does: Provides persistence operations for accounts.
// How it works: Spring Data JPA supplies CRUD methods using the mapped Account entity and its UUID.

// Why this file is needed: Account queries need to share the app's persistence layer.

// Beginner explanation: Spring Data supplies standard database actions such as save and find, so this interface can describe which kind of record it works with.
