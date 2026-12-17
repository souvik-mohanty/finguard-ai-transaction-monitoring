# Use an isolated Python image for the embedding and reranking sidecar.
FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt app.py ./
RUN pip install --no-cache-dir -r requirements.txt
EXPOSE 8090
# The container starts the HTTP interface the backend calls for retrieval models.
CMD ["uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8090"]

# TECHNICAL OVERVIEW
#
# Responsibility
# Packages the Python retrieval HTTP service.
#
# How the file fits into FinGuard
# It installs the sidecar dependencies, copies the
# FastAPI application and starts Uvicorn on the
# retrieval port.
#
# Why the boundary exists
# The retrieval service needs a repeatable container
# build.
#
# Execution and data flow
# The image installs the retrieval dependencies, copies
# the service code and starts its server. Runtime model
# initialization is separate from the Java application's
# startup logic.
#
# Design reasoning and trade-offs
# The sidecar has its own CPU and memory demands.
# Availability, model caching and health endpoints
# matter when deploying multiple replicas.
#
# First place to read
# Use an isolated Python image for the embedding and
# reranking sidecar.
#
# Second place to read
# The container starts the HTTP interface the backend
# calls for retrieval models.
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


# What this does: Packages the Python retrieval HTTP service.
# How it works: It installs the sidecar dependencies, copies the FastAPI application and starts Uvicorn on the retrieval port.

# Why this file is needed: The retrieval service needs a repeatable container build.

# Beginner explanation: Docker installs the listed Python tools and starts the HTTP server that the Java backend calls for evidence searches.
