package com.finguard.monitoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class Outbox {
    public record Event(UUID eventId, UUID aggregateId, int schemaVersion) {}
    private record Pending(UUID id, String topic, UUID aggregate) {}

    private final JdbcTemplate db;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;

    Outbox(JdbcTemplate db, KafkaTemplate<String, String> kafka, ObjectMapper json) {
        this.db = db;
        this.kafka = kafka;
        this.json = json;
    }

    public void add(String topic, UUID aggregate) {
        db.update("insert into outbox(id, topic, aggregate_id) values (?, ?, ?)",
            UUID.randomUUID(), topic, aggregate);
    }

    @Scheduled(fixedDelayString = "${finguard.outbox-delay:1000}", scheduler = "outboxScheduler")
    @Transactional
    public void publish() {
        // Claim pending rows while allowing another dispatcher to skip those already locked.
        var pending = db.query("""
            select id, topic, aggregate_id from outbox where published_at is null
            order by created_at limit 20 for update skip locked
            """, (rs, i) -> new Pending(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class)));
        for (var row : pending) {
            try {
                // A broker acknowledgment comes before marking the database record published.
                kafka.send(row.topic(), row.aggregate().toString(),
                    json.writeValueAsString(new Event(row.id(), row.aggregate(), 1))).get(5, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Outbox publisher interrupted", ex);
            } catch (Exception ex) {
                throw new IllegalStateException("Outbox publish failed", ex);
            }
            db.update("update outbox set published_at=now() where id=?", row.id());
        }
    }

    Event parse(String payload) throws JsonProcessingException {
        Event event = json.readValue(payload, Event.class);
        if (event.eventId() == null || event.aggregateId() == null || event.schemaVersion() != 1) {
            throw new IllegalArgumentException("Invalid event");
        }
        return event;
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Publishes durable database events to Kafka.
//
// How the file fits into FinGuard
// Business transactions write event intent to
// PostgreSQL. A scheduled publisher locks a batch of
// pending rows, sends versioned messages using the
// aggregate ID as key and marks successful publications.
//
// Why the boundary exists
// A saved transaction must keep an event to publish even
// if Kafka is temporarily unavailable.
//
// Execution and data flow
// The application records event intent in PostgreSQL; a
// scheduled publisher reads bounded pending batches and
// sends versioned messages keyed by aggregate UUID.
// Successful publishing marks the corresponding row.
//
// Design reasoning and trade-offs
// The broker send and DB update do not share an atomic
// commit. If a send is acknowledged before a failed
// database commit, a later attempt can publish it again.
//
// First place to read
// Claim pending rows while allowing another dispatcher
// to skip those already locked.
//
// Second place to read
// A broker acknowledgment comes before marking the
// database record published.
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


// What this does: Publishes durable database events to Kafka.
// How it works: Business transactions write event intent to PostgreSQL. A scheduled publisher locks a batch of pending rows, sends versioned messages using the aggregate ID as key and marks successful publications.

// Why this file is needed: A saved transaction must keep an event to publish even if Kafka is temporarily unavailable.

// Beginner explanation: The database saves a note about what happened. A background task sends those notes to Kafka and marks the sent ones.
