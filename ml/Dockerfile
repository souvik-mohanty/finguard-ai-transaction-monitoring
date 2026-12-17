# Start from a compatible Python training environment.
FROM python:3.12-slim AS train
WORKDIR /app
COPY requirements.txt train.py ./
RUN pip install --no-cache-dir -r requirements.txt
# Produce the model files as an image build artifact.
RUN python train.py --output /models

# TECHNICAL OVERVIEW
#
# Responsibility
# Builds an image containing the trained anomaly model.
#
# How the file fits into FinGuard
# The Python image installs ML dependencies and runs the
# training script to export the artifact and metadata
# under /models.
#
# Why the boundary exists
# Training needs an environment that can be built
# independently of a developer's local Python setup.
#
# Execution and data flow
# This image installs the training requirements and then
# executes the model training and export script. That
# script reports evaluations and writes the ONNX model
# and metadata.
#
# Design reasoning and trade-offs
# Repeatable build environments reduce machine-specific
# dependency drift. The important output is the model
# artifact and its contract rather than a long-running
# HTTP process.
#
# First place to read
# Start from a compatible Python training environment.
#
# Second place to read
# Produce the model files as an image build artifact.
#
# Trace the caller and dependencies
# Locate the caller or runtime that reads this file,
# then inspect which arguments, ports, paths or files it
# expects.
#
# Check the contract before editing
# Check the consumer of the generated output before
# changing a name or path that crosses a service
# boundary.
#
# Verify the behavior
# Verify changes through the normal build or launch
# command and inspect output from the affected service.
#
# Before extending the implementation
# Use an existing caller or test as a concrete example.
# Track where each value changes representation, where
# errors surface, and which component owns the resulting
# state.
#


# What this does: Builds an image containing the trained anomaly model.
# How it works: The Python image installs ML dependencies and runs the training script to export the artifact and metadata under /models.

# Why this file is needed: Training needs an environment that can be built independently of a developer's local Python setup.

# Beginner explanation: Docker installs Python tools and runs the model training program inside an isolated image.
