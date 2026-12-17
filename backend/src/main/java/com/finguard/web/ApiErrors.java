package com.finguard.web;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

// Map shared MVC exceptions at a single boundary.
@RestControllerAdvice
class ApiErrors extends ResponseEntityExceptionHandler {
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // Return a standard response body the frontend can display consistently.
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "Request validation failed");
        problem.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
            .map(error -> new FieldIssue(error.getField(), error.getDefaultMessage()))
            .toList());
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    @ExceptionHandler({DataIntegrityViolationException.class, OptimisticLockingFailureException.class})
    ProblemDetail conflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Request conflicts with existing data");
    }

    record FieldIssue(String field, String message) {}
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Returns consistent client-facing error details.
//
// How the file fits into FinGuard
// Controller advice maps validation failures, database
// constraints and optimistic-lock conflicts to
// structured HTTP problem responses.
//
// Why the boundary exists
// Clients need consistent error responses for invalid
// requests and write conflicts.
//
// Execution and data flow
// Exception handlers translate validation and
// persistence conflicts into HTTP problem responses. A
// validation response can include field-level errors
// without exposing database internals.
//
// Design reasoning and trade-offs
// A stable error contract makes client code and tests
// easier to reason about. Security filter failures and
// unexpected exceptions may be handled at different
// boundaries.
//
// First place to read
// Map shared MVC exceptions at a single boundary.
//
// Second place to read
// Return a standard response body the frontend can
// display consistently.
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


// What this does: Returns consistent client-facing error details.
// How it works: Controller advice maps validation failures, database constraints and optimistic-lock conflicts to structured HTTP problem responses.

// Why this file is needed: Clients need consistent error responses for invalid requests and write conflicts.

// Beginner explanation: When a request fails in a known way, this class returns an explanation the browser can show instead of an internal exception.
