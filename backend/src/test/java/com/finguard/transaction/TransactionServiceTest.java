package com.finguard.transaction;

import com.finguard.account.AccountRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {
    // Use test doubles for infrastructure so this suite targets service rules.
    @Mock private TransactionRepository transactions;
    @Mock private AccountRepository accounts;
    @Mock private com.finguard.monitoring.JobQueue jobs;
    @InjectMocks private TransactionService service;

    private final UUID accountId = UUID.randomUUID();
    private final Instant occurredAt = Instant.parse("2025-01-01T00:00:00Z");
    private final BigDecimal amount = new BigDecimal("4500.50");
    private final TransactionService.Details details =
        new TransactionService.Details(amount, "INR", occurredAt);

    @Test
    void createsRecordedTransactionWithExactAmount() {
        when(accounts.existsById(accountId)).thenReturn(true);
        when(transactions.saveAndFlush(any(FinancialTransaction.class))).thenAnswer(call -> call.getArgument(0));

        var result = service.create(accountId, details);

        assertThat(result.id()).isNotNull();
        assertThat(result.accountId()).isEqualTo(accountId);
        assertThat(result.amount()).isEqualByComparingTo(amount);
        assertThat(result.status()).isEqualTo(FinancialTransaction.Status.RECORDED);
    }

    @Test
    void rejectsMissingAccountWithoutWritingTransaction() {
        assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.create(accountId, details))
            .satisfies(ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        // Invalid requests must stop before touching persistence when that is the expected contract.
        verifyNoInteractions(transactions);
    }

    @Test
    void rejectsUnknownCurrency() {
        when(accounts.existsById(accountId)).thenReturn(true);
        var invalid = new TransactionService.Details(amount, "ZZZ", occurredAt);

        assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.create(accountId, invalid))
            .satisfies(ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(transactions);
    }

    @Test
    void rejectsInvertedDateRangeBeforeQuerying() {
        var filters = new TransactionService.Filters(null, occurredAt, occurredAt.minusSeconds(1),
            null, null, null);

        assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.list(filters, PageRequest.of(0, 20)))
            .satisfies(ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(transactions);
    }

    @Test
    void deletingTwiceRetainsVoidedRecordAndBlocksEdits() {
        var transaction = new FinancialTransaction(accountId, amount, "INR", occurredAt);
        when(transactions.findById(transaction.id())).thenReturn(Optional.of(transaction));
        when(transactions.lockById(transaction.id())).thenReturn(Optional.of(transaction));

        service.delete(transaction.id());
        service.delete(transaction.id());

        assertThat(service.get(transaction.id()).status()).isEqualTo(FinancialTransaction.Status.VOIDED);
        assertThatExceptionOfType(ResponseStatusException.class)
            .isThrownBy(() -> service.update(transaction.id(), details))
            .satisfies(ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Checks key transaction-service behaviors without a
// running server.
//
// How the file fits into FinGuard
// JUnit and Mockito create controlled account and
// transaction scenarios and assert the service results
// and repository or jobs interactions.
//
// Why the boundary exists
// Core transaction rules need quick regression tests
// without starting a database.
//
// Execution and data flow
// The suite builds a transaction service with mocked
// dependencies. It checks recorded money amounts,
// invalid account and currency handling, invalid date
// ranges and repeated void behavior.
//
// Design reasoning and trade-offs
// Unit tests execute quickly and avoid network setup.
// Real transaction rollback and locking still require
// integration tests with a database.
//
// First place to read
// Use test doubles for infrastructure so this suite
// targets service rules.
//
// Second place to read
// Invalid requests must stop before touching persistence
// when that is the expected contract.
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


// What this does: Checks key transaction-service behaviors without a running server.
// How it works: JUnit and Mockito create controlled account and transaction scenarios and assert the service results and repository or jobs interactions.

// Why this file is needed: Core transaction rules need quick regression tests without starting a database.

// Beginner explanation: The tests give the service simple stand-ins for its dependencies and check what it does when a transaction is recorded or voided, or when the input breaks a rule.
