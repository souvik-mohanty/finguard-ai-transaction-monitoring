"""Train and evaluate a reproducible synthetic-data baseline, then export ONNX."""
import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
import onnxruntime as ort
import pandas as pd
from sklearn.ensemble import IsolationForest
from sklearn.metrics import average_precision_score, confusion_matrix, precision_recall_fscore_support
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler
from skl2onnx import to_onnx

# Treat this ordering as a shared interface between Python and Java.
FEATURES = ["amount", "hour_utc", "count_1h", "avg_amount", "amount_ratio", "account_age_days", "new_beneficiary", "location_change"]


def dataset(seed, size):
    rng = np.random.default_rng(seed)
    fraud = rng.random(size) < .04
    average = np.exp(rng.normal(8.3, .6, size))
    ratio = np.exp(rng.normal(0, .35, size))
    ratio[fraud] *= rng.uniform(4, 30, fraud.sum())
    hour = rng.integers(8, 23, size)
    hour[fraud] = rng.integers(0, 24, fraud.sum())
    count = rng.poisson(.8, size)
    count[fraud] += rng.integers(3, 14, fraud.sum())
    age = rng.integers(0, 2000, size)
    new_beneficiary = rng.random(size) < np.where(fraud, .75, .10)
    location_change = rng.random(size) < np.where(fraud, .45, .04)
    values = (average * ratio, hour, count, average, ratio, age,
              new_beneficiary.astype(np.int8), location_change.astype(np.int8))
    return pd.DataFrame(dict(zip(FEATURES, values))), fraud


def metrics(y, scores, threshold):
    prediction = scores >= threshold
    precision, recall, f1, _ = precision_recall_fscore_support(
        y, prediction, average="binary", zero_division=0
    )
    return dict(precision=precision, recall=recall, f1=f1,
                average_precision=average_precision_score(y, scores),
                confusion_matrix=confusion_matrix(y, prediction, labels=[False, True]).tolist())


def fit_baseline(training):
    # Only the training fold fits the preprocessing and anomaly estimator.
    return make_pipeline(StandardScaler(),
                         IsolationForest(n_estimators=100, contamination=.04, random_state=42)).fit(training)


def main(output):
    train, _ = dataset(42, 8000)
    valid, valid_labels = dataset(43, 3000)
    test, labels = dataset(44, 3000)
    train, valid, test = [x.to_numpy(dtype=np.float32) for x in (train, valid, test)]
    pipeline = fit_baseline(train)
    forest = pipeline.named_steps["isolationforest"]
    validation_scores = -pipeline.score_samples(valid)
    threshold = max(np.quantile(validation_scores, np.linspace(.88, .995, 50)),
                    key=lambda t: metrics(valid_labels, validation_scores, t)["f1"])
    score = -pipeline.score_samples(test)
    model = to_onnx(pipeline, train[:1], target_opset={"": 17, "ai.onnx.ml": 3},
                    options={id(forest): {"score_samples": True}})
    model.graph.name = "finguard-isolation-forest"
    artifact = model.SerializeToString()
    session = ort.InferenceSession(artifact, providers=["CPUExecutionProvider"])
    output_name = session.get_outputs()[2].name
    converted = session.run([output_name], {session.get_inputs()[0].name: test})[0].ravel()
    np.testing.assert_allclose(-converted, score, atol=2e-5)
    digest = hashlib.sha256(artifact).hexdigest()
    output.mkdir(parents=True, exist_ok=True)
    (output / "anomaly.onnx").write_bytes(artifact)
    metadata = dict(version=digest, features=FEATURES, threshold=float(threshold), output=output_name,
                    data="synthetic", isolation_forest=metrics(labels, score, threshold),
                    rule_baseline=metrics(labels, np.maximum(test[:, 4] / 5, test[:, 2] / 5), 1),
                    parity_max_error=float(np.max(np.abs(score + converted))))
    (output / "metadata.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    print(json.dumps(metadata, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", type=Path, default=Path("models"))
    main(parser.parse_args().output)

# TECHNICAL OVERVIEW
#
# Responsibility
# Trains and exports the default anomaly detector.
#
# How the file fits into FinGuard
# It generates independent synthetic train, validation
# and test data, fits a scaler and Isolation Forest,
# tunes a threshold, compares a rule baseline and
# verifies ONNX output before writing the artifact and
# metadata.
#
# Why the boundary exists
# The Java scorer needs a trained, verified model
# artifact and a matching feature contract.
#
# Execution and data flow
# The program generates separate synthetic training,
# validation and holdout datasets, fits preprocessing
# and Isolation Forest, tunes the cutoff on validation
# and reports comparison metrics on the holdout. It
# exports an ONNX artifact and checks numerical
# agreement.
#
# Design reasoning and trade-offs
# Train-serving agreement depends on feature
# definitions, array order, output name, score direction
# and threshold. The synthetic experiment documents
# behavior on its generator and needs representative
# data before supporting production claims.
#
# First place to read
# Treat this ordering as a shared interface between
# Python and Java.
#
# Second place to read
# Only the training fold fits the preprocessing and
# anomaly estimator.
#
# Trace the caller and dependencies
# Read the executable entry point or HTTP handler to see
# how arguments and inputs enter the program before
# tracing the helper functions.
#
# Check the contract before editing
# Use synthetic records and a known model or fixture
# when replaying the steps locally.
#
# Verify the behavior
# Check whether changing data order, network response
# shape, or model version affects reproducibility before
# comparing new output to earlier runs.
#
# Before extending the implementation
# Use an existing caller or test as a concrete example.
# Track where each value changes representation, where
# errors surface, and which component owns the resulting
# state.
#


# What this does: Trains and exports the default anomaly detector.
# How it works: It generates independent synthetic train, validation and test data, fits a scaler and Isolation Forest, tunes a threshold, compares a rule baseline and verifies ONNX output before writing the artifact and metadata.

# Why this file is needed: The Java scorer needs a trained, verified model artifact and a matching feature contract.

# Beginner explanation: This script creates practice data, teaches a model what unusual activity looks like, checks the results and exports a file Java can read.
