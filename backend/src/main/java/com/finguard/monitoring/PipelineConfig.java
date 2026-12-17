package com.finguard.monitoring;

import java.util.stream.Stream;
import org.springframework.context.annotation.*;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.*;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@EnableScheduling
class PipelineConfig {
    @Bean
    KafkaAdmin.NewTopics topics() {
        return new KafkaAdmin.NewTopics(Stream.of("transaction-created", "anomaly-detected",
                "investigation-requested", "investigation-completed", "investigation-failed",
                "transaction-created.DLT", "anomaly-detected.DLT")
            .map(name -> TopicBuilder.name(name).partitions(2).replicas(1).build())
            .toArray(org.apache.kafka.clients.admin.NewTopic[]::new));
    }

    @Bean
    // Centralize which failures retry and where permanently failing messages go.
    DefaultErrorHandler kafkaErrors(KafkaTemplate<String, String> kafka) {
        var recoverer = new DeadLetterPublishingRecoverer(kafka,
            (record, ex) -> new org.apache.kafka.common.TopicPartition(record.topic() + ".DLT", record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 3));
    }

    @Bean
    // Give different background jobs their own scheduler so they can progress independently.
    ThreadPoolTaskScheduler outboxScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("outbox-");
        return scheduler;
    }

    @Bean
    ThreadPoolTaskScheduler investigationScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("investigation-");
        return scheduler;
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Configures Kafka topics, retry recovery and scheduled
// executors.
//
// How the file fits into FinGuard
// It creates the main and dead-letter topics, wires
// bounded retries and partition-matched dead-letter
// publishing, and provides separate schedulers for
// outbox and investigation work.
//
// Why the boundary exists
// Kafka listeners and scheduled jobs need consistent
// retry settings and separate execution resources.
//
// Execution and data flow
// Spring configuration creates Kafka error handling and
// dedicated schedulers. A failed event can move to the
// appropriate dead-letter topic after retries.
// Investigation and outbox workloads have separate
// scheduling resources.
//
// Design reasoning and trade-offs
// Retry and scheduling policy affects throughput and
// incident recovery. A dead-letter topic needs an
// inspection and replay procedure in an operational
// deployment.
//
// First place to read
// Centralize which failures retry and where permanently
// failing messages go.
//
// Second place to read
// Give different background jobs their own scheduler so
// they can progress independently.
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


// What this does: Configures Kafka topics, retry recovery and scheduled executors.
// How it works: It creates the main and dead-letter topics, wires bounded retries and partition-matched dead-letter publishing, and provides separate schedulers for outbox and investigation work.

// Why this file is needed: Kafka listeners and scheduled jobs need consistent retry settings and separate execution resources.

// Beginner explanation: This file sets up the timers and tells Kafka which failures to retry and where to send messages it still cannot handle.
