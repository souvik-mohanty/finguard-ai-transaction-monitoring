package com.finguard.monitoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class InvestigationEvents {
    private final Outbox outbox;
    private final Consumer<UUID> scheduler;

    InvestigationEvents(Outbox outbox, Consumer<UUID> scheduler) {
        this.outbox = outbox;
        this.scheduler = scheduler;
    }

    // A separate consumer group subscribes to flagged transactions.
    @KafkaListener(topics="anomaly-detected",groupId="finguard-investigations")
    void consume(String payload) throws JsonProcessingException {
        // Delegate to the case-creation operation instead of running the model in the listener.
        scheduler.accept(outbox.parse(payload).aggregateId());
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Starts case scheduling when a high-risk transaction
// event arrives.
//
// How the file fits into FinGuard
// A dedicated Kafka listener parses the event and passes
// the transaction UUID to the investigation scheduler.
//
// Why the boundary exists
// High-risk scoring results must reach the investigation
// scheduler asynchronously.
//
// Execution and data flow
// The listener deserializes the outbox event and passes
// its transaction identifier to the scheduler. It uses
// the case store through a narrow consumer interface.
//
// Design reasoning and trade-offs
// The case uniqueness rule makes duplicate Kafka
// delivery safe. Slow retrieval and chat work run in the
// separate investigation worker.
//
// First place to read
// A separate consumer group subscribes to flagged
// transactions.
//
// Second place to read
// Delegate to the case-creation operation instead of
// running the model in the listener.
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


// What this does: Starts case scheduling when a high-risk transaction event arrives.
// How it works: A dedicated Kafka listener parses the event and passes the transaction UUID to the investigation scheduler.

// Why this file is needed: High-risk scoring results must reach the investigation scheduler asynchronously.

// Beginner explanation: This listener reads the Kafka message for a flagged transfer and hands it to the code that opens an investigation.
