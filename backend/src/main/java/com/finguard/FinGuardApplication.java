package com.finguard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
// Spring Boot uses this class's package as the root for component discovery.
public class FinGuardApplication {
    // Passing the original arguments lets Spring apply command-line configuration overrides.
    public static void main(String[] args) {
        SpringApplication.run(FinGuardApplication.class, args);
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Starts the Spring Boot backend.
//
// How the file fits into FinGuard
// The main method runs the application context, which
// discovers configuration, services, controllers and
// other components in the project packages.
//
// Why the boundary exists
// It gives the Java service a single startup entry
// point.
//
// Execution and data flow
// Startup scans feature packages and builds one
// application context. Boot binds environment and
// profile settings before opening infrastructure
// connections. A startup exception prevents an
// apparently healthy partial Java service.
//
// Design reasoning and trade-offs
// This class delegates business work to managed beans;
// it defines no transaction or authentication rules.
// Moving the startup class to another package may change
// which components are discovered.
//
// First place to read
// Spring Boot uses this class's package as the root for
// component discovery.
//
// Second place to read
// Passing the original arguments lets Spring apply
// command-line configuration overrides.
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


// What this does: Starts the Spring Boot backend.
// How it works: The main method runs the application context, which discovers configuration, services, controllers and other components in the project packages.

// Why this file is needed: It gives the Java service a single startup entry point.

// Beginner explanation: When you run the app, this class tells Spring Boot to start and connect the pieces that handle requests and background work.
