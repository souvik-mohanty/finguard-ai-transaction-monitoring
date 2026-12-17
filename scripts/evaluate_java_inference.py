"""Compare persisted Java scores with scikit-learn on the same feature snapshots."""
import argparse
import json
import os
from pathlib import Path
import sys
from urllib.request import Request, urlopen

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "ml"))
from train import FEATURES, dataset, fit_baseline


# Compare the Java response using its persisted feature snapshot.
def evaluate(url, transaction_ids, token):
    def get(path):
        request = Request(url.rstrip("/") + "/api/v1" + path, headers={"Authorization": "Bearer " + token})
        with urlopen(request, timeout=30) as response:
            return json.load(response)

    metadata = get("/anomaly/model-info")
    if metadata["data"] != "synthetic" or metadata["features"] != FEATURES:
        # Rebuild the Python reference so both scorers receive equivalent inputs.
        raise ValueError("This reference is for the bundled synthetic training contract")
    # Persisted features are available in the administrator's score collection.
    remaining = set(transaction_ids)
    by_id = {}
    page = 0
    while remaining:
        batch = get(f"/anomaly/results?page={page}")
        if not batch:
            raise ValueError(f"Missing persisted scores for {', '.join(sorted(remaining))}")
        for row in batch:
            tx = row["transaction_id"]
            if tx in remaining:
                by_id[tx] = row
                remaining.remove(tx)
        page += 1
    rows = [by_id[tx] for tx in transaction_ids]
    if any(row["model_version"] != metadata["version"] for row in rows):
        raise ValueError("Choose scores from the currently active model version")

    train, _ = dataset(42, 8000)
    reference = fit_baseline(train.to_numpy(dtype=np.float32))
    snapshots = []
    for row in rows:
        features = row["features"]
        if isinstance(features, dict) and features.get("type") == "jsonb":
            features = json.loads(features["value"])
        snapshots.append([features[name] for name in FEATURES])
    scores = -reference.score_samples(np.asarray(snapshots, dtype=np.float32))
    java_scores = np.asarray([row["score"] for row in rows])
    np.testing.assert_allclose(java_scores, scores, rtol=0, atol=2e-5)
    expected_risk = np.where(scores >= metadata["threshold"], "HIGH", "NORMAL")
    np.testing.assert_array_equal([row["risk"] for row in rows], expected_risk)
    print(f"Compared {len(rows)} persisted Java scores. "
          f"Max absolute error: {np.max(np.abs(java_scores - scores)):.3g}. All risk labels agree.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", default="http://127.0.0.1:5173")
    parser.add_argument("transaction_id", nargs="+")
    args = parser.parse_args()
    evaluate(args.url, args.transaction_id, os.environ["FINGUARD_TOKEN"])

# TECHNICAL OVERVIEW
#
# Responsibility
# Checks live Java anomaly scores against the Python
# training reference.
#
# How the file fits into FinGuard
# It reads saved feature snapshots and the active model
# contract over the API, rebuilds the synthetic
# reference and compares scores and risk labels for
# matching artifact versions.
#
# Why the boundary exists
# The exported model needs to be checked against real
# serving results, not only training output.
#
# Execution and data flow
# The evaluator reads stored Java anomaly scores and
# features from the API, reconstructs the training
# reference and checks score and risk label agreement
# for matching artifact versions.
#
# Design reasoning and trade-offs
# Verifying the same ordered inputs isolates serving
# differences from feature extraction differences.
# Matching artifact identity keeps an accidental model
# upgrade from invalidating comparison.
#
# First place to read
# Compare the Java response using its persisted feature
# snapshot.
#
# Second place to read
# Rebuild the Python reference so both scorers receive
# equivalent inputs.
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


# What this does: Checks live Java anomaly scores against the Python training reference.
# How it works: It reads saved feature snapshots and the active model contract over the API, rebuilds the synthetic reference and compares scores and risk labels for matching artifact versions.

# Why this file is needed: The exported model needs to be checked against real serving results, not only training output.

# Beginner explanation: The script compares model scores produced through the Java service with expected output and reports the differences.
