package com.finguard.monitoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
class AnomalyController {
    record ScoreRequest(@NotNull UUID transactionId) {}
    enum ScoreStatus { PENDING, SCORED, VOIDED }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ScoreView(@JsonProperty("transaction_id") UUID transactionId, ScoreStatus status,
                     Double score, String risk, @JsonProperty("model_version") String modelVersion,
                     @JsonProperty("scored_at") Instant scoredAt, String explanation) {}

    private final JdbcTemplate db;
    private final AnomalyService scoring;
    private final ModelScorer model;
    private final Outbox outbox;

    AnomalyController(JdbcTemplate db, AnomalyService scoring, ModelScorer model, Outbox outbox) {
        this.db = db;
        this.scoring = scoring;
        this.model = model;
        this.outbox = outbox;
    }

    // This path scores a transaction after its creation event reaches Kafka.
    @KafkaListener(topics = "transaction-created", groupId = "finguard-scoring")
    void consume(String payload) throws JsonProcessingException {
        scoring.score(outbox.parse(payload).aggregateId());
    }

    // The manual scoring endpoint delegates to the same service as the listener.
    @PostMapping("/anomaly/score")
    Object score(@Valid @RequestBody ScoreRequest request) { return scoring.score(request.transactionId()); }

    @GetMapping("/anomaly/model-info")
    Object metadata() { return model.metadata(); }

    @GetMapping("/anomaly/results")
    Object results(@RequestParam(defaultValue = "0") int page) {
        if (page < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page");
        return db.queryForList("select * from anomaly_results order by scored_at desc, transaction_id limit 50 offset ?",
            50L * page);
    }

    @GetMapping({"/anomaly/results/{id}", "/transactions/{id}/anomaly"})
    ScoreView result(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        boolean admin = jwt.getClaimAsStringList("roles").contains("ADMIN");
        UUID ownerId = UUID.fromString(jwt.getSubject());
        // Join ownership and result lookup so pending records and scored records use the same boundary.
        return db.query("""
            select t.status, t.statement_direction, r.score, r.risk, r.model_version, r.scored_at
            from transactions t join accounts a on a.id=t.account_id
            left join anomaly_results r on r.transaction_id=t.id
            where t.id=? and (? or a.owner_id=?)
            """, (rs, row) -> {
                String risk = rs.getString("risk");
                if (risk != null) {
                    String explanation = risk.equals("HIGH")
                        ? "Unusual activity detected. Review this transaction. Higher model scores indicate more unusual activity."
                        : "The model did not flag this transaction. Higher model scores indicate more unusual activity.";
                    if (rs.getString("statement_direction") != null) {
                        explanation += " This statement gives a posting date only. The model uses noon UTC and zero hourly activity.";
                    }
                    return new ScoreView(id, ScoreStatus.SCORED, rs.getDouble("score"), risk,
                        rs.getString("model_version"), rs.getTimestamp("scored_at").toInstant(), explanation);
                }
                boolean voided = "VOIDED".equals(rs.getString("status"));
                return new ScoreView(id, voided ? ScoreStatus.VOIDED : ScoreStatus.PENDING, null, null, null, null,
                    voided ? "This transaction was voided before scoring." : "FinGuard is waiting for the anomaly score.");
            }, id, admin, ownerId).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found"));
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Exposes score results and receives transaction-created
// Kafka events.
//
// How the file fits into FinGuard
// The listener validates the event through the outbox
// parser and calls scoring. The REST endpoints allow an
// administrator to trigger scoring and clients to query
// results or model metadata.
//
// Why the boundary exists
// The dashboard and test tools need access to saved
// anomaly scores and model details.
//
// Execution and data flow
// This file connects Kafka intake and HTTP score APIs to
// AnomalyService. GET endpoints read persisted results
// and the model-info route describes the active model.
// Page bounds protect collection queries.
//
// Design reasoning and trade-offs
// A shared scoring service gives manual and
// broker-triggered requests the same duplicate, locking
// and state checks.
//
// First place to read
// This path scores a transaction after its creation
// event reaches Kafka.
//
// Second place to read
// The manual scoring endpoint delegates to the same
// service as the listener.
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


// What this does: Exposes score results and receives transaction-created Kafka events.
// How it works: The listener validates the event through the outbox parser and calls scoring. The REST endpoints allow an administrator to trigger scoring and clients to query results or model metadata.

// Why this file is needed: The dashboard and test tools need access to saved anomaly scores and model details.

// Beginner explanation: The browser can ask this controller for a transfer's score. If scoring has finished, it reads the result from the database.
