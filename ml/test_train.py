import numpy as np

from train import FEATURES, dataset, main


# Keep these checks local so training regressions are easy to detect.
def test_features_are_stable():
    data, labels = dataset(42, 2000)
    # Use explicit assertions to catch contract or metric regressions.
    assert list(data) == FEATURES
    assert np.isfinite(data.to_numpy()).all()
    assert 0 < labels.mean() < .1
    np.testing.assert_allclose(data.amount / data.avg_amount, data.amount_ratio)


def test_model_export_and_parity(tmp_path):
    main(tmp_path)
    assert (tmp_path / "anomaly.onnx").stat().st_size > 0

# TECHNICAL OVERVIEW
#
# Responsibility
# Tests the synthetic feature contract and model export.
#
# How the file fits into FinGuard
# Pytest checks the generated columns, finite values and
# amount ratio, then runs the training and parity checks
# in a temporary directory.
#
# Why the boundary exists
# The model export and data generator need quick checks
# before their output reaches the backend.
#
# Execution and data flow
# Python tests check parts of the synthetic generation
# and model export pipeline. They exercise invariants
# and output behavior without a running Java
# application.
#
# Design reasoning and trade-offs
# Keep test inputs small and deterministic. Live Java
# parity is a separate check because it verifies
# extraction, transport and ONNX serving against actual
# stored feature values.
#
# First place to read
# Keep these checks local so training regressions are
# easy to detect.
#
# Second place to read
# Use explicit assertions to catch contract or metric
# regressions.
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


# What this does: Tests the synthetic feature contract and model export.
# How it works: Pytest checks the generated columns, finite values and amount ratio, then runs the training and parity checks in a temporary directory.

# Why this file is needed: The model export and data generator need quick checks before their output reaches the backend.

# Beginner explanation: The tests generate a small dataset and run training and export checks so common mistakes are caught early.
