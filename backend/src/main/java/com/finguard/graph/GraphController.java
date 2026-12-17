package com.finguard.graph;

import java.util.Map;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class GraphController {
    record Link(@NotNull UUID destinationId, @NotBlank @Pattern(regexp="BENEFICIARY|MERCHANT|TRANSFER") String kind) {}
    private final GraphService graph;
    GraphController(GraphService graph) { this.graph = graph; }

    // Account graph reads are routed separately from the writes that add links.
    @GetMapping("/accounts/{id}/relationships")
    Object relationships(@PathVariable UUID id) { return graph.relationships(id); }

    @PostMapping("/accounts/{id}/relationships")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void link(@PathVariable UUID id, @Valid @RequestBody Link link) { graph.link(id, link.destinationId(), link.kind()); }

    @GetMapping("/accounts/{id}/connected-transactions")
    Object transactions(@PathVariable UUID id) { return graph.connectedTransactions(id); }

    @GetMapping("/transactions/{id}/network")
    Object network(@PathVariable UUID id) {
        UUID account = graph.accountForTransaction(id);
        // Return one structured response for the transaction and its network context.
        return Map.of("accountId", account, "relationships", graph.relationships(account),
            "connectedTransactions", graph.connectedTransactions(account),
            "beneficiaryActivity", graph.beneficiaryActivity(id).orElseGet(Map::of));
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Exposes account links, connected transactions and
// transaction network context.
//
// How the file fits into FinGuard
// It validates link creation inputs and combines
// relationship traversal, related transaction scores and
// beneficiary statistics in the network response.
//
// Why the boundary exists
// The UI needs an API for inspecting account connections
// and related transfers.
//
// Execution and data flow
// The HTTP API provides account relationships, related
// transfers and a transaction's network context.
// Endpoints delegate graph queries to the graph service
// and validate link input before recording it.
//
// Design reasoning and trade-offs
// Keeping graph lookup in a service lets API and
// investigations share traversal rules. The link
// endpoints are governed by the authorization policy.
//
// First place to read
// Account graph reads are routed separately from the
// writes that add links.
//
// Second place to read
// Return one structured response for the transaction and
// its network context.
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


// What this does: Exposes account links, connected transactions and transaction network context.
// How it works: It validates link creation inputs and combines relationship traversal, related transaction scores and beneficiary statistics in the network response.

// Why this file is needed: The UI needs an API for inspecting account connections and related transfers.

// Beginner explanation: When the dashboard asks how one account is connected to others, this controller returns the links the graph service found.
