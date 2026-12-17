package com.finguard.investigation;

import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.context.annotation.*;

@Configuration
class InvestigationScheduling {
    // Expose only the case-creation operation needed by the database queue worker.
    @Bean
    Consumer<UUID> scheduleInvestigation(CaseStore cases) {
        // Refer to the store method so transaction handling stays in the store.
        return cases::create;
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Wires the operation that schedules an investigation.
//
// How the file fits into FinGuard
// It exposes a UUID consumer that delegates to the case
// store, where duplicate scheduling requests resolve to
// the existing case.
//
// Why the boundary exists
// The queue worker needs a narrow entry point to
// create or reuse a case without running the
// investigation.
//
// Execution and data flow
// This configuration adapts a UUID-to-case operation to
// the consumer interface used by the queue worker. The store
// handles idempotent case creation; this bean does not
// run the scheduled investigation loop.
//
// Design reasoning and trade-offs
// The adapter keeps the listener independent of chat,
// retrieval and job execution. Case work remains durable
// even if the worker starts later.
//
// First place to read
// Expose only the case-creation operation needed by the
// database queue worker.
//
// Second place to read
// Refer to the store method so transaction handling
// stays in the store.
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


// What this does: Wires the operation that schedules an investigation.
// How it works: It exposes a UUID consumer that delegates to the case store, where duplicate scheduling requests resolve to the existing case.

// Why this file is needed: The queue worker needs a narrow entry point to create or reuse a case without running the investigation.

// Beginner explanation: When the database queue contains a case creation job, this small connector asks the case store to open a case. The investigation worker picks it up later.
