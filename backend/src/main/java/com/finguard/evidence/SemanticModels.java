package com.finguard.evidence;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class SemanticModels {
    // HTTP calls are bounded so a slow model cannot occupy the worker forever.
    private final RestClient client;

    SemanticModels(@Value("${RETRIEVAL_URL:http://localhost:8090}") String url) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(35));
        client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    float[][] embed(List<String> texts) {
        // The sidecar returns vectors in the same order as the texts sent.
        var vectors = client.post().uri("/embed").body(Map.of("texts", texts))
            .retrieve().body(float[][].class);
        if (vectors == null || vectors.length != texts.size()) {
            throw new IllegalStateException("Invalid embedding batch");
        }
        return vectors;
    }

    float[] rerank(String query, List<String> texts) {
        var scores = client.post().uri("/rerank").body(Map.of("query", query, "texts", texts))
            .retrieve().body(float[].class);
        if (scores == null || scores.length != texts.size()) {
            throw new IllegalStateException("Invalid reranker result");
        }
        return scores;
    }

    static String vector(float[] values) {
        if (values.length != 384) throw new IllegalStateException("Expected 384 embedding dimensions");
        return java.util.Arrays.toString(values);
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Connects the Java evidence service to the Python
// embedding and reranking service.
//
// How the file fits into FinGuard
// It sends batched text or query-passage requests over
// HTTP and converts embedding output into the vector
// representation used by PostgreSQL.
//
// Why the boundary exists
// The backend needs a way to call the separate Python
// retrieval models.
//
// Execution and data flow
// The Java adapter prepares HTTP requests for embeddings
// and reranking and checks the returned data shape. The
// Python sidecar owns model execution and its model
// dependencies.
//
// Design reasoning and trade-offs
// The application retains responsibility for database
// search and evidence provenance. Timeouts and shape
// checks catch provider failures at the boundary.
//
// First place to read
// HTTP calls are bounded so a slow model cannot occupy
// the worker forever.
//
// Second place to read
// The sidecar returns vectors in the same order as the
// texts sent.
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


// What this does: Connects the Java evidence service to the Python embedding and reranking service.
// How it works: It sends batched text or query-passage requests over HTTP and converts embedding output into the vector representation used by PostgreSQL.

// Why this file is needed: The backend needs a way to call the separate Python retrieval models.

// Beginner explanation: This class sends text to another local service, which turns passages into vectors or sorts them by relevance to a question.
