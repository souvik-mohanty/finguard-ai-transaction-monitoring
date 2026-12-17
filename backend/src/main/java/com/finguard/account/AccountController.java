package com.finguard.account;

import com.finguard.auth.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/accounts")
class AccountController {
    record CreateAccount(UUID ownerId, @NotBlank @Pattern(regexp = Account.BANK_NUMBER) String bankAccountNumber) {}
    record BankNumber(@NotBlank @Pattern(regexp = Account.BANK_NUMBER) String bankAccountNumber) {}
    record AccountView(UUID id, UUID ownerId, Instant createdAt, String bankAccountNumber) {}

    private final AccountRepository accounts;
    private final UserRepository users;

    AccountController(AccountRepository accounts, UserRepository users) {
        this.accounts = accounts;
        this.users = users;
    }

    // The authenticated request is mapped to a DTO before database work begins.
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    AccountView create(@Valid @RequestBody CreateAccount request, @AuthenticationPrincipal Jwt jwt) {
        UUID caller = UUID.fromString(jwt.getSubject());
        UUID ownerId = request.ownerId() == null ? caller : request.ownerId();
        if (!caller.equals(ownerId) && !jwt.getClaimAsStringList("roles").contains("ADMIN")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Customers can create only their own accounts");
        }
        if (!users.existsById(ownerId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Account owner not found");
        }
        Account account = accounts.save(new Account(ownerId, request.bankAccountNumber()));
        // Return the account fields the caller needs without exposing the persistence object.
        return view(account);
    }

    @PutMapping("/{id}/bank-number")
    @Transactional
    AccountView link(@PathVariable UUID id, @Valid @RequestBody BankNumber request,
                     @AuthenticationPrincipal Jwt jwt) {
        var account = accounts.findByIdAndOwnerId(id, UUID.fromString(jwt.getSubject()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found"));
        if (account.bankAccountNumber() != null && !account.bankAccountNumber().equals(request.bankAccountNumber())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This account already has a bank account number");
        }
        account.linkBankNumber(request.bankAccountNumber());
        return view(account);
    }

    @GetMapping
    List<AccountView> list(@AuthenticationPrincipal Jwt jwt) {
        return accounts.findByOwnerIdOrderByCreatedAtDescIdDesc(UUID.fromString(jwt.getSubject()))
            .stream().map(this::view).toList();
    }

    private AccountView view(Account account) {
        return new AccountView(account.id(), account.ownerId(), account.createdAt(), account.bankAccountNumber());
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Exposes the account creation API.
//
// How the file fits into FinGuard
// It validates the owner ID, checks that the user
// exists, saves an account and returns its identifiers.
//
// Why the boundary exists
// Clients need an authenticated entry point for account
// creation.
//
// Execution and data flow
// The controller accepts validated account input, checks
// that the supplied owner exists and returns an account
// view. A bad owner ID is handled before saving the
// account. Account creation is protected by Spring
// Security.
//
// Design reasoning and trade-offs
// The response contract can change independently of how
// JPA stores an account. Request validation and a
// durable relationship constraint address different
// failure cases.
//
// First place to read
// The authenticated request is mapped to a DTO before
// database work begins.
//
// Second place to read
// Return the account fields the caller needs without
// exposing the persistence object.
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


// What this does: Exposes the account creation API.
// How it works: It validates the owner ID, checks that the user exists, saves an account and returns its identifiers.

// Why this file is needed: Clients need an authenticated entry point for account creation.

// Beginner explanation: When a user sends account details to the API, this controller checks the request and asks the account code to save it.
