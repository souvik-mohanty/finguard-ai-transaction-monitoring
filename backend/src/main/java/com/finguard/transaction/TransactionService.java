package com.finguard.transaction;

import com.finguard.account.Account;
import com.finguard.account.AccountRepository;
import com.finguard.monitoring.JobQueue;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
class TransactionService {
    record Details(BigDecimal amount, String currency, Instant occurredAt, UUID beneficiaryId, String location) {
        Details(BigDecimal amount, String currency, Instant occurredAt) {
            this(amount, currency, occurredAt, null, null);
        }
    }
    record Filters(UUID accountId, Instant from, Instant to, BigDecimal minAmount,
                   BigDecimal maxAmount, FinancialTransaction.Status status) {}
    record View(UUID id, UUID accountId, BigDecimal amount, String currency,
                Instant occurredAt, FinancialTransaction.Status status, UUID beneficiaryId, String location,
                String statementDirection, String statementDescription, String statementReference) {
        static View from(FinancialTransaction t) {
            return new View(t.id(), t.accountId(), t.amount(), t.currency(), t.occurredAt(), t.status(), t.beneficiaryId(),
                t.location(), t.statementDirection(), t.statementDescription(), t.statementReference());
        }
    }

    private final TransactionRepository transactions;
    private final AccountRepository accounts;

    private final JobQueue jobs;

    TransactionService(TransactionRepository transactions, AccountRepository accounts, JobQueue jobs) {
        this.jobs = jobs;
        this.transactions = transactions;
        this.accounts = accounts;
    }

    UUID findBankAccount(UUID ownerId, String bankAccountNumber) {
        return accounts.findByOwnerIdAndBankAccountNumber(ownerId, bankAccountNumber)
            .map(Account::id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bank account not found"));
    }

    @Transactional
    View create(UUID accountId, Details details) {
        return create(accountId, details, null);
    }

    @Transactional
    View create(UUID accountId, Details details, UUID ownerId) {
        requireAccount(accountId, ownerId);
        if (details.beneficiaryId() != null && ownerId != null) {
            requireAccount(details.beneficiaryId(), ownerId);
        }
        validateCurrency(details.currency());
        var transaction = new FinancialTransaction(accountId, details.amount(), details.currency(), details.occurredAt());
        applyContext(transaction, details);
        return saveAndQueue(transaction);
    }

    @Transactional
    View importStatementRow(UUID accountId, Details details, String direction, String description, String reference, String key) {
        validateCurrency(details.currency());
        var transaction = new FinancialTransaction(accountId, details.amount(), details.currency(), details.occurredAt());
        transaction.setStatement(direction, description, reference, key);
        return saveAndQueue(transaction);
    }

    private View saveAndQueue(FinancialTransaction transaction) {
        // The JDBC job insert immediately checks its foreign key against the JPA row.
        transaction = transactions.saveAndFlush(transaction);
        jobs.add(JobQueue.Type.SCORE, transaction.id());
        return View.from(transaction);
    }

    View get(UUID id) {
        return get(id, null);
    }

    View get(UUID id, UUID ownerId) {
        var transaction = requireTransaction(id);
        if (ownerId != null && !accounts.existsByIdAndOwnerId(transaction.accountId(), ownerId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found");
        }
        return View.from(transaction);
    }

    Page<View> list(Filters filters, Pageable page) {
        return list(filters, page, null);
    }

    Page<View> list(Filters filters, Pageable page, UUID ownerId) {
        if ((filters.from() != null && filters.to() != null && filters.from().isAfter(filters.to()))
                || (filters.minAmount() != null && filters.maxAmount() != null
                    && filters.minAmount().compareTo(filters.maxAmount()) > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid date or amount range");
        }
        if (filters.accountId() != null) {
            requireAccount(filters.accountId(), ownerId);
        }
        Specification<FinancialTransaction> criteria = (root, query, cb) -> {
            var predicates = new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            // Apply ownership before pagination so totals cannot include another customer's activity.
            if (ownerId != null) {
                var ownedAccounts = query.subquery(UUID.class);
                var account = ownedAccounts.from(Account.class);
                ownedAccounts.select(account.get("id")).where(cb.equal(account.get("ownerId"), ownerId));
                predicates.add(root.get("accountId").in(ownedAccounts));
            }
            if (filters.accountId() != null) predicates.add(cb.equal(root.get("accountId"), filters.accountId()));
            if (filters.from() != null) predicates.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), filters.from()));
            if (filters.to() != null) predicates.add(cb.lessThanOrEqualTo(root.get("occurredAt"), filters.to()));
            if (filters.minAmount() != null) predicates.add(cb.ge(root.get("amount"), filters.minAmount()));
            if (filters.maxAmount() != null) predicates.add(cb.le(root.get("amount"), filters.maxAmount()));
            if (filters.status() != null) predicates.add(cb.equal(root.get("status"), filters.status()));
            return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        Sort sort = Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"));
        // Bound and order the result for predictable pagination.
        return transactions.findAll(criteria, PageRequest.of(page.getPageNumber(), page.getPageSize(), sort))
            .map(View::from);
    }

    @Transactional
    View update(UUID id, Details details) {
        FinancialTransaction transaction = lockTransaction(id);
        if (transaction.status() == FinancialTransaction.Status.VOIDED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Voided transactions cannot be edited");
        }
        if (transactions.hasScore(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Scored transactions cannot be edited");
        }
        validateCurrency(details.currency());
        applyContext(transaction, details);
        transaction.update(details.amount(), details.currency(), details.occurredAt());
        return View.from(transaction);
    }

    @Transactional
    void delete(UUID id) {
        lockTransaction(id).voidTransaction();
    }

    private void applyContext(FinancialTransaction transaction, Details details) {
        if (details.beneficiaryId() != null) {
            if (details.beneficiaryId().equals(transaction.accountId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Beneficiary must differ from source account");
            }
            requireAccount(details.beneficiaryId());
        }
        String location = details.location() == null ? null : details.location().strip();
        transaction.setContext(details.beneficiaryId(),
            location == null || location.isEmpty() ? null : location.toUpperCase(java.util.Locale.ROOT));
    }

    private FinancialTransaction lockTransaction(UUID id) {
        return transactions.lockById(id).orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found"));
    }

    private FinancialTransaction requireTransaction(UUID id) {
        return transactions.findById(id).orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found"));
    }

    private void requireAccount(UUID id) {
        requireAccount(id, null);
    }

    private void requireAccount(UUID id, UUID ownerId) {
        if (!(ownerId == null ? accounts.existsById(id) : accounts.existsByIdAndOwnerId(id, ownerId))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found");
        }
    }

    private void validateCurrency(String currency) {
        try {
            Currency.getInstance(currency);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown ISO currency code");
        }
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Enforces transaction recording and modification rules.
//
// How the file fits into FinGuard
// It validates reference data, commits transaction
// intake with its scoring job, constructs paginated
// filters and locks transaction rows before applying
// edits or voiding.
//
// Why the boundary exists
// Transaction rules, persistence and event creation need
// a shared transaction boundary.
//
// Execution and data flow
// The service validates transfer rules and uses JPA to
// read or write transactions. It coordinates the job queue
// write on creation, query predicates for listing and
// lifecycle checks before changing an existing record.
//
// Design reasoning and trade-offs
// Database work that must succeed together belongs in
// the same transaction. A PostgreSQL worker claims the job later,
// so API success does not mean scoring has finished.
//
// First place to read
// The transaction and its event intent share the same
// database transaction.
//
// Second place to read
// Bound and order the result for predictable pagination.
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


// What this does: Enforces transaction recording and modification rules.
// How it works: It validates reference data, commits transaction intake with its scoring job, constructs paginated filters and locks transaction rows before applying edits or voiding.

// Why this file is needed: Transaction rules, persistence and event creation need a shared transaction boundary.

// Beginner explanation: When you submit a transfer, this service checks the rules and saves both the transfer and a note for the background pipeline.
