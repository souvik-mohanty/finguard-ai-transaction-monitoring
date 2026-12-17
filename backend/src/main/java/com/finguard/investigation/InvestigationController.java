package com.finguard.investigation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
class InvestigationController {
    record Start(@NotNull UUID transactionId) {}
    record Decision(@NotBlank @Size(max=2000) String note) {}
    private final CaseStore cases;
    private final ObjectMapper json;

    InvestigationController(CaseStore cases, ObjectMapper json) {
        this.cases = cases;
        this.json = json;
    }

    @PostMapping("/investigations")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Object start(@Valid @RequestBody Start request) { return Map.of("id", cases.create(request.transactionId())); }

    @GetMapping("/investigations")
    Object list(@RequestParam(defaultValue="0") int page) { return cases.list(false, page); }

    @GetMapping("/investigations/{id}")
    Object get(@PathVariable UUID id) {
        var result = new LinkedHashMap<>(cases.get(id));
        result.remove("lease");
        result.put("report", reportValue(result.get("report")));
        return result;
    }

    @GetMapping("/investigations/{id}/report")
    Object report(@PathVariable UUID id) {
        var value = reportValue(cases.get(id).get("report"));
        if (value == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Report not available");
        return value;
    }

    private JsonNode reportValue(Object value) {
        if (value == null) return null;
        try {
            return json.readTree(value.toString());
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Stored report is invalid", ex);
        }
    }

    @PostMapping("/investigations/{id}/verify")
    @ResponseStatus(HttpStatus.ACCEPTED)
    // Use the verified principal to identify the auditor making a decision.
    void verify(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        cases.verifyAgain(id, UUID.fromString(jwt.getSubject()));
    }

    @GetMapping("/audit/pending")
    Object pending(@RequestParam(defaultValue="0") int page) { return cases.list(true, page); }

    @GetMapping("/audit/{id}/history")
    Object history(@PathVariable UUID id) { return cases.history(id); }

    @PostMapping("/audit/{id}/{action:approve|reject|escalate|request-evidence}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decide(@PathVariable UUID id, @PathVariable String action, @Valid @RequestBody Decision decision,
                @AuthenticationPrincipal Jwt jwt) {
        String state = switch(action) {
            case "approve" -> "APPROVED";
            case "reject" -> "REJECTED";
            case "escalate" -> "ESCALATED";
            case "request-evidence" -> "EVIDENCE_REQUESTED";
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
        // CaseStore enforces the transition and records its history.
        cases.decide(id, UUID.fromString(jwt.getSubject()), state, decision.note());
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Exposes investigation and audit actions.
//
// How the file fits into FinGuard
// It delegates case creation and reads to the
// investigation services and passes the verified auditor
// identity into review and verification requests.
//
// Why the boundary exists
// The UI needs endpoints for case details, progress and
// authorized decisions.
//
// Execution and data flow
// The controller exposes investigation details, reports
// and history, plus authorized case actions. It obtains
// actor identity from authentication and forwards
// decisions to the durable store.
//
// Design reasoning and trade-offs
// The API cannot let callers forge an auditor ID or
// bypass state rules. Business rules stay in CaseStore,
// where concurrent decisions can be checked at write
// time.
//
// First place to read
// Use the verified principal to identify the auditor
// making a decision.
//
// Second place to read
// CaseStore enforces the transition and records its
// history.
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


// What this does: Exposes investigation and audit actions.
// How it works: It delegates case creation and reads to the investigation services and passes the verified auditor identity into review and verification requests.

// Why this file is needed: The UI needs endpoints for case details, progress and authorized decisions.

// Beginner explanation: The dashboard calls this controller to show a case or send an auditor's decision, such as approving or escalating it.
