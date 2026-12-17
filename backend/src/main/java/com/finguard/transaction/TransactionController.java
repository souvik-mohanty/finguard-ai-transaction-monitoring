package com.finguard.transaction;

import com.finguard.account.Account;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/transactions")
class TransactionController {
    record Input(@NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount,
                 @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
                 @NotNull @PastOrPresent Instant occurredAt, UUID beneficiaryId,
                 @Size(max=80) @Pattern(regexp="[A-Za-z0-9 .,_-]*") String location) {
        TransactionService.Details details() {
            return new TransactionService.Details(amount, currency, occurredAt, beneficiaryId, location);
        }
    }

    record Create(UUID accountId, @Pattern(regexp = Account.BANK_NUMBER) String bankAccountNumber,
                  @NotNull @Valid Input transaction) {
        @AssertTrue(message = "Supply either bankAccountNumber or accountId")
        public boolean isSourceAccountSpecified() {
            return (accountId == null) != (bankAccountNumber == null);
        }
    }

    record FilterParams(Instant from, Instant to, BigDecimal minAmount, BigDecimal maxAmount,
                        FinancialTransaction.Status status) {
        TransactionService.Filters forAccount(UUID accountId) {
            return new TransactionService.Filters(accountId, from, to, minAmount, maxAmount, status);
        }
    }

    record Results(List<TransactionService.View> content, int page, int size, long totalElements,
                   int totalPages) {
        static Results from(Page<TransactionService.View> page) {
            return new Results(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
        }
    }

    private final TransactionService service;

    TransactionController(TransactionService service) {
        this.service = service;
    }

    // Validate the payload before calling the transactional service.
    @PostMapping
    ResponseEntity<TransactionService.View> create(@Valid @RequestBody Create request, @AuthenticationPrincipal Jwt jwt) {
        UUID accountId = request.bankAccountNumber() == null ? request.accountId() :
            service.findBankAccount(UUID.fromString(jwt.getSubject()), request.bankAccountNumber());
        var result = service.create(accountId, request.transaction().details(), customerScope(jwt));
        return ResponseEntity.created(URI.create("/api/v1/transactions/" + result.id())).body(result);
    }

    @GetMapping("/{id}")
    TransactionService.View get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.get(id, customerScope(jwt));
    }

    @GetMapping
    Results list(@RequestParam(required = false) UUID accountId, @ModelAttribute FilterParams filters,
                 // Paging limits the number of transaction records returned in one response.
                 Pageable page, @AuthenticationPrincipal Jwt jwt) {
        return Results.from(service.list(filters.forAccount(accountId), page, customerScope(jwt)));
    }

    @GetMapping("/account/{id}")
    Results byAccount(@PathVariable UUID id, @ModelAttribute FilterParams filters, Pageable page,
                      @AuthenticationPrincipal Jwt jwt) {
        return Results.from(service.list(filters.forAccount(id), page, customerScope(jwt)));
    }

    // Derive customer identity from the signed subject, never from submitted data.
    private UUID customerScope(Jwt jwt) {
        return jwt.getClaimAsStringList("roles").contains("ADMIN") ? null : UUID.fromString(jwt.getSubject());
    }

    @PutMapping("/{id}")
    TransactionService.View update(@PathVariable UUID id, @Valid @RequestBody Input input) {
        return service.update(id, input.details());
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Exposes creation, listing, lookup, update and voiding
// for transactions.
//
// How the file fits into FinGuard
// It binds validated request records and paging filters,
// then delegates business rules and persistence to the
// transaction service.
//
// Why the boundary exists
// Clients need a consistent HTTP interface to record,
// inspect and manage transactions.
//
// Execution and data flow
// The REST layer binds JSON requests and filter
// parameters, validates DTOs and invokes the service.
// The public response shape is distinct from the
// database entity. Read endpoints use bounded page
// requests.
//
// Design reasoning and trade-offs
// HTTP validation catches malformed input early. Domain
// invariants and concurrency controls still apply inside
// the service and database.
//
// First place to read
// Validate the payload before calling the transactional
// service.
//
// Second place to read
// Paging limits the number of transaction records
// returned in one response.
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


// What this does: Exposes creation, listing, lookup, update and voiding for transactions.
// How it works: It binds validated request records and paging filters, then delegates business rules and persistence to the transaction service.

// Why this file is needed: Clients need a consistent HTTP interface to record, inspect and manage transactions.

// Beginner explanation: The controller turns browser requests into Java values, checks them and calls the service. It turns the result into an HTTP response.
