# Build the trained model before assembling the Java runtime image.
FROM python:3.12-slim AS model
WORKDIR /train
COPY ml/requirements.txt ml/train.py ./
RUN pip install --no-cache-dir -r requirements.txt && python train.py --output /models
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY backend/pom.xml .
COPY backend/src src
RUN mvn -B -ntp package
# The final stage keeps the runtime artifacts without the build tools.
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/backend-0.1.0-SNAPSHOT.jar app.jar
COPY --from=model /models /models
ENV MODEL_DIRECTORY=/models
USER 10001
ENTRYPOINT ["java","-jar","app.jar"]

# TECHNICAL OVERVIEW
#
# Responsibility
# Builds the backend image together with its anomaly
# model.
#
# How the file fits into FinGuard
# Separate build stages train and export ONNX and
# package Java. The final Java runtime image copies both
# artifacts and starts the application as a nonroot
# user.
#
# Why the boundary exists
# A deployed backend needs both its Java application and
# a trained ONNX model.
#
# Execution and data flow
# One stage trains and exports the ONNX model, another
# builds the Spring Boot artifact, and the runtime stage
# carries the resulting model and JAR. Build and runtime
# dependencies are separated by the image stages.
#
# Design reasoning and trade-offs
# The container keeps inference local to Java while
# making model artifacts reproducible. Model metadata
# and artifact hashes still have to match at startup.
#
# First place to read
# Build the trained model before assembling the Java
# runtime image.
#
# Second place to read
# The final stage keeps the runtime artifacts without
# the build tools.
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


# What this does: Builds the backend image together with its anomaly model.
# How it works: Separate build stages train and export ONNX and package Java. The final Java runtime image copies both artifacts and starts the application as a nonroot user.

# Why this file is needed: A deployed backend needs both its Java application and a trained ONNX model.

# Beginner explanation: The container build trains the model, builds the Java app and copies the finished artifacts into the image used to run it.
