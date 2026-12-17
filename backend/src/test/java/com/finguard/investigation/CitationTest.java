package com.finguard.investigation;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finguard.evidence.EvidenceService.Passage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ByteArrayResource;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CitationTest {
    // Keep these checks independent of a live chat provider.
    @Test
    void acceptsOneStrictVerdictAndRejectsAmbiguousOrCoercedResponses() throws Exception {
        ObjectProvider<ChatModel> noChat = mock();
        var worker = new InvestigationWorker(null, null, null, null, new ObjectMapper(), noChat,
            null, new ByteArrayResource(new byte[0]), "", "http://localhost:11435", "/v1/chat/completions",
            false, false);
        // Assert the application decision, not the model's ability to reason.
        assertThat(worker.parse("{\"supported\":true,\"reason\":\"Supported\"}", InvestigationWorker.Verdict.class))
            .isEqualTo(new InvestigationWorker.Verdict(true, "Supported"));
        for (String malformed : List.of(
            "{\"supported\":\"true\",\"reason\":\"Coercion\"}",
            "{\"supported\":false,\"supported\":true,\"reason\":\"Duplicate\"}",
            "{\"supported\":true,\"reason\":\"Extra\",\"decision\":\"APPROVED\"}",
            "{\"supported\":true,\"reason\":\"Trailing\"} {}",
            "x".repeat(8_001))) {
            assertThat(worker.parse(malformed, InvestigationWorker.Verdict.class)).isNull();
        }
    }

    @Test
    void keepsInternalIdentifiersAndMetadataOutOfThePrompt() {
        UUID id = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        var context = new InvestigationContext(Map.of("id", id, "account_id", account,
            "feature_values", "private-feature", "risk", "HIGH", "amount", 450000), List.of(),
            List.of(new Passage(id, id, "private title", "v1", "scope", "https://example.test", 2,
                "Contact person@example.test. api_key=private-value " + "x".repeat(2000))), 4);
        assertThat(context.storedIds).containsEntry("TX", id.toString());
        assertThat(context.evidence.toString()).contains("HIGH", "450000", "[redacted]")
            .doesNotContain(id.toString(), account.toString(), "private-feature", "private title",
                "person@example.test", "private-value", "x".repeat(1601));
    }

    @Test
    void rejectsOversizeOrSensitiveModelOutputEvenWithARealCitation() {
        for (String claim : List.of("x".repeat(401), "Contact person@example.test",
            "Read https://example.test", "api_key=do-not-echo")) {
            var draft = new InvestigationWorker.Draft("Observed facts",
                List.of(new InvestigationWorker.Finding(claim, List.of("TX"))));
            assertThat(InvestigationWorker.validCitations(draft, Set.of("TX"))).isFalse();
        }
    }

    @Test
    void requiresExplicitOptInForRemoteAndFixtureChat() {
        assertThat(InvestigationWorker.allowedProvider("http://127.0.0.1:11435", false, false)).isTrue();
        assertThat(InvestigationWorker.allowedProvider("https://api.example.test", false, false)).isFalse();
        assertThat(InvestigationWorker.allowedProvider("https://api.example.test", true, false)).isTrue();
        assertThat(InvestigationWorker.allowedProvider("http://api.example.test", true, false)).isFalse();
        assertThat(InvestigationWorker.allowedProvider("http://chat-fixture:8091", false, true)).isTrue();
        assertThat(InvestigationWorker.allowedProvider("https://name:password@api.example.test", true, false)).isFalse();
    }

    @Test
    void rejectsAnAbsoluteCompletionsUrlEvenWithAnAllowedBaseUrl() {
        ObjectProvider<ChatModel> chat = mock();
        when(chat.getIfAvailable()).thenReturn(mock(ChatModel.class));
        assertThatThrownBy(() -> new InvestigationWorker(null, null, null, null, new ObjectMapper(), chat,
            null, new ByteArrayResource(new byte[0]), "", "http://localhost:11435", "https://api.example.test/path",
            false, false)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsOnlyKnownEvidenceIdsForEachClaim() {
        var valid = new InvestigationWorker.Draft("Observed facts",
            List.of(new InvestigationWorker.Finding("The transfer was recorded", List.of("TX1"))));
        var invalid = new InvestigationWorker.Draft("Observed facts",
            List.of(new InvestigationWorker.Finding("A policy requires escalation", List.of("made-up-page"))));
        assertThat(InvestigationWorker.validCitations(valid, Set.of("TX1"))).isTrue();
        assertThat(InvestigationWorker.validCitations(invalid, Set.of("TX1"))).isFalse();
    }

    @Test
    void rejectsAClaimWithoutCitationsEvenWhenOtherClaimsAreCited() {
        var draft = new InvestigationWorker.Draft("Observed facts",
            List.of(new InvestigationWorker.Finding("The transfer was recorded", List.of("TX1")),
                    new InvestigationWorker.Finding("The transfer must be escalated", List.of())));
        assertThat(InvestigationWorker.validCitations(draft, Set.of("TX1"))).isFalse();
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Tests the rule that every finding needs a valid
// citation.
//
// How the file fits into FinGuard
// It supplies drafts with known and missing evidence IDs
// and checks the deterministic citation validator.
//
// Why the boundary exists
// Evidence validation and handling need predictable
// tests that do not depend on a live language model.
//
// Execution and data flow
// These tests exercise deterministic evidence gates and
// investigation context behavior using small synthetic
// examples. Assertions cover accepted and rejected
// citation structures and privacy-related boundaries.
//
// Design reasoning and trade-offs
// Deterministic tests catch regressions early. Live
// semantic behavior must be evaluated separately with
// labelled evidence and the intended provider.
//
// First place to read
// Keep these checks independent of a live chat provider.
//
// Second place to read
// Assert the application decision, not the model's
// ability to reason.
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


// What this does: Tests the rule that every finding needs a valid citation.
// How it works: It supplies drafts with known and missing evidence IDs and checks the deterministic citation validator.

// Why this file is needed: Evidence validation and handling need predictable tests that do not depend on a live language model.

// Beginner explanation: The tests supply small sets of claims and evidence to check how the investigation code handles citations and context.
