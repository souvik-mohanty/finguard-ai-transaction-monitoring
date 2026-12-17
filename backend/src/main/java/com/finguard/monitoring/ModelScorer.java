package com.finguard.monitoring;

import ai.onnxruntime.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class ModelScorer {
    static final List<String> FEATURES = List.of(
        "amount", "hour_utc", "count_1h", "avg_amount", "amount_ratio", "account_age_days", "new_beneficiary", "location_change");
    private final OrtEnvironment environment = OrtEnvironment.getEnvironment();
    private final OrtSession session;
    private final String input;
    private final String output;
    private final JsonNode metadata;

    ModelScorer(ObjectMapper json, @Value("${MODEL_DIRECTORY:models}") Path directory)
            throws IOException, OrtException, NoSuchAlgorithmException {
        metadata = json.readTree(directory.resolve("metadata.json").toFile());
        if (!json.valueToTree(FEATURES).equals(metadata.path("features"))) {
            throw new IllegalStateException("Model feature schema differs from Java feature schema");
        }
        output = metadata.required("output").asText();
        byte[] artifact = Files.readAllBytes(directory.resolve("anomaly.onnx"));
        // The model bytes must match the digest recorded by the training export.
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(artifact));
        if (!digest.equals(version())) {
            throw new IllegalStateException("ONNX artifact does not match model metadata");
        }
        try (var options = new OrtSession.SessionOptions()) {
            session = environment.createSession(artifact, options);
        }
        input = session.getInputNames().iterator().next();
    }

    double score(float[] features) {
        // Create a float input tensor in the order the exported model expects.
        try (var tensor = OnnxTensor.createTensor(environment, new float[][] {features});
             var result = session.run(java.util.Map.of(input, tensor))) {
            var value = (OnnxTensor) result.get(output).orElseThrow();
            double score = -value.getFloatBuffer().get();
            if (!Double.isFinite(score)) {
                throw new IllegalStateException("Model returned a non-finite score");
            }
            return score;
        } catch (OrtException ex) {
            throw new IllegalStateException("ONNX inference failed", ex);
        }
    }

    JsonNode metadata() { return metadata.deepCopy(); }
    String version() { return metadata.required("version").asText(); }
    boolean high(double score) { return score >= metadata.required("threshold").asDouble(); }

    @PreDestroy
    void close() throws OrtException { session.close(); }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Loads and executes the bundled ONNX anomaly model.
//
// How the file fits into FinGuard
// It verifies the artifact digest and feature order,
// scores a float tensor with a shared session, reverses
// the raw score direction and compares the result with
// the saved threshold.
//
// Why the boundary exists
// The Java service needs to run the trained model and
// check that its inputs match training.
//
// Execution and data flow
// The scorer loads ONNX Runtime and model metadata,
// validates the feature contract and artifact digest,
// and creates a reusable session. Each call supplies
// feature values and extracts the anomaly score.
//
// Design reasoning and trade-offs
// Per-call resources are closed after inference and the
// session closes with the bean. Training and serving
// must agree on shape, order, output name, score
// direction and threshold.
//
// First place to read
// The model bytes must match the digest recorded by the
// training export.
//
// Second place to read
// Create a float input tensor in the order the exported
// model expects.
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


// What this does: Loads and executes the bundled ONNX anomaly model.
// How it works: It verifies the artifact digest and feature order, scores a float tensor with a shared session, reverses the raw score direction and compares the result with the saved threshold.

// Why this file is needed: The Java service needs to run the trained model and check that its inputs match training.

// Beginner explanation: Training makes a model file. This class opens it, feeds the transaction numbers in the expected order and reads back the score.
