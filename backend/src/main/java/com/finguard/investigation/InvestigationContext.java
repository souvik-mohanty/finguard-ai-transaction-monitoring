package com.finguard.investigation;

import com.finguard.evidence.EvidenceService.Passage;
import java.util.*;
import java.util.regex.Pattern;

final class InvestigationContext {
    // These patterns mask selected forms of sensitive data in excerpts going to the model.
    private static final Pattern SENSITIVE_TEXT = Pattern.compile(
        "(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}"
        + "|https?://[^\\s<>]+|\\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\b");
    private static final Pattern SECRETS = Pattern.compile(
        "(?i)\\b(?:password|api[ _-]?key|secret|token)\\s*[:=]\\s*[^\\s,;]+"
        + "|\\bbearer\\s+[A-Z0-9._~+/=-]+|\\b[0-9]{9,}\\b");

    final Map<String, Object> evidence = new LinkedHashMap<>();
    // Keep the alias-to-source mapping local for citation validation and later display.
    final Map<String, String> storedIds = new LinkedHashMap<>();

    InvestigationContext(Map<String, Object> transaction, List<Map<String, Object>> history,
                         List<Passage> policies, int relationshipCount) {
        var subject = select(transaction, "amount", "currency", "occurred_at", "status", "score", "risk");
        if (transaction.get("beneficiary_activity_prior_30_days") instanceof Map<?, ?> activity) {
            subject.put("beneficiary_activity_prior_30_days",
                select(activity, "transfer_count", "sender_count", "source_transfer_count", "high_risk_count"));
        }
        subject.put("relationship_observations", relationshipCount);
        add("TX", transaction.get("id"), subject);
        history.stream().limit(8).forEach(row -> add("H" + evidence.size(), row.get("id"),
            select(row, "amount", "currency", "occurred_at")));
        policies.stream().limit(4).forEach(passage -> add("P" + evidence.size(), passage.id(),
            Map.of("page", passage.pageNumber(), "excerpt", redactedExcerpt(passage.content()))));
    }

    private void add(String alias, Object id, Object value) {
        evidence.put(alias, value);
        storedIds.put(alias, id.toString());
    }

    private static Map<String, Object> select(Map<?, ?> row, String... keys) {
        var result = new LinkedHashMap<String, Object>();
        for (String key : keys) {
            if (row.get(key) != null) result.put(key, row.get(key));
        }
        return result;
    }

    static String redactedExcerpt(String content) {
        int length = content.codePointCount(0, content.length());
        if (length > 1600) {
            int end = content.offsetByCodePoints(0, 1600);
            while (end > 0 && !Character.isWhitespace(content.charAt(end))) end--;
            content = content.substring(0, end);
        }
        String cleaned = SENSITIVE_TEXT.matcher(content).replaceAll("[redacted]");
        cleaned = SECRETS.matcher(cleaned).replaceAll("[redacted]");
        return cleaned.substring(0, cleaned.offsetByCodePoints(0, Math.min(1600, cleaned.codePointCount(0, cleaned.length()))));
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Constructs the minimum evidence sent to the chat
// models.
//
// How the file fits into FinGuard
// It selects approved fields, substitutes case-local
// citations, and redacts common identifiers and secrets
// from bounded excerpts.
//
// Why the boundary exists
// The model should receive only the evidence and
// identifiers needed to review a case.
//
// Execution and data flow
// The context selects a limited set of transaction and
// relationship facts and a bounded number of prior
// transfers and policy passages. It assigns short
// aliases and masks matching sensitive text in excerpts.
//
// Design reasoning and trade-offs
// Data minimization reduces exposure and prompt size.
// Pattern-based masking is limited and must not be
// treated as a complete privacy guarantee.
//
// First place to read
// These patterns mask selected forms of sensitive data
// in excerpts going to the model.
//
// Second place to read
// Keep the alias-to-source mapping local for citation
// validation and later display.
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


// What this does: Constructs the minimum evidence sent to the chat models.
// How it works: It selects approved fields, substitutes case-local citations, and redacts common identifiers and secrets from bounded excerpts.

// Why this file is needed: The model should receive only the evidence and identifiers needed to review a case.

// Beginner explanation: This class builds a smaller set of facts for the model. It masks certain sensitive text and keeps a local mapping from short labels to real source IDs.
