"""Evaluate Isolation Forest on a separately supplied labelled benchmark CSV."""
import argparse

import numpy as np
import pandas as pd
from sklearn.ensemble import IsolationForest
from sklearn.model_selection import train_test_split

from train import metrics


def benchmark(path):
    # Load the separately supplied labelled card dataset for evaluation.
    data = pd.read_csv(path)
    required = {"Time", "Amount", "Class", *(f"V{i}" for i in range(1, 29))}
    if not required.issubset(data.columns) or data[list(required)].isna().any().any():
        raise ValueError("Expected complete Time, Amount, Class and V1–V28 columns")
    labels = data.pop("Class").astype(int)
    print("Rows:", len(data), "Class distribution:", labels.value_counts().to_dict())
    print(data[["Time", "Amount"]].describe().to_string())
    # Keep evaluation examples separate from training and cutoff selection.
    training, test, _, test_labels = train_test_split(data, labels, test_size=.2,
                                                     random_state=44, stratify=labels)
    training, validation, _, validation_labels = train_test_split(
        training, labels.loc[training.index], test_size=.25, random_state=43,
        stratify=labels.loc[training.index])
    forest = IsolationForest(n_estimators=100, contamination=.02, random_state=42).fit(training)
    validation_scores = -forest.score_samples(validation)
    threshold = max(np.quantile(validation_scores, np.linspace(.95, .999, 40)),
                    key=lambda t: metrics(validation_labels, validation_scores, t)["f1"])
    print("Isolation Forest:", metrics(test_labels, -forest.score_samples(test), threshold))
    print("Amount rule:", metrics(test_labels, test.Amount, float(training.Amount.quantile(.99))))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("csv")
    benchmark(parser.parse_args().csv)

# TECHNICAL OVERVIEW
#
# Responsibility
# Benchmarks Isolation Forest against an amount rule on
# a separate labelled card dataset.
#
# How the file fits into FinGuard
# It validates the CSV, stratifies the data, selects the
# forest threshold on validation examples and reports
# metrics for both methods on held-out data.
#
# Why the boundary exists
# The project needs a second model comparison beyond its
# synthetic transaction generator.
#
# Execution and data flow
# This script compares Isolation Forest with a simple
# rule on a separate public-card dataset using
# transformed features. Holdout labels are used to
# evaluate positive retrieval and precision.
#
# Design reasoning and trade-offs
# The benchmark is useful to see behavior under class
# imbalance. Its transformed fields do not match the
# operational feature vector, so its model is not
# exported for use by FinGuard.
#
# First place to read
# Load the separately supplied labelled card dataset for
# evaluation.
#
# Second place to read
# Keep evaluation examples separate from training and
# cutoff selection.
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


# What this does: Benchmarks Isolation Forest against an amount rule on a separate labelled card dataset.
# How it works: It validates the CSV, stratifies the data, selects the forest threshold on validation examples and reports metrics for both methods on held-out data.

# Why this file is needed: The project needs a second model comparison beyond its synthetic transaction generator.

# Beginner explanation: This script reads a separately supplied card dataset and compares how well the model and a simple rule find labelled anomalies.
