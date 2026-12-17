"""Internal semantic retrieval models. The HTTP API is private to Compose."""
from contextlib import asynccontextmanager
from threading import Lock

from fastapi import FastAPI
from pydantic import BaseModel, Field
from sentence_transformers import CrossEncoder, SentenceTransformer


@asynccontextmanager
async def load_models(app):
    # Load the embedding model once so requests can reuse it.
    app.state.encoder = SentenceTransformer("sentence-transformers/all-MiniLM-L6-v2", device="cpu")
    app.state.reranker = None
    app.state.reranker_lock = Lock()
    yield


app = FastAPI(lifespan=load_models)


class TextBatch(BaseModel):
    texts: list[str] = Field(min_length=1, max_length=64)


class Candidates(TextBatch):
    query: str = Field(min_length=1, max_length=2000)


@app.get("/health")
def health():
    return {"status": "UP"}


@app.post("/embed")
def embed(request: TextBatch):
    return app.state.encoder.encode(request.texts, normalize_embeddings=True).tolist()


@app.post("/rerank")
# Reranking compares each candidate jointly with the query.
def rerank(request: Candidates):
    # Load the benchmark model only on the first explicit reranking request.
    with app.state.reranker_lock:
        if app.state.reranker is None:
            app.state.reranker = CrossEncoder("cross-encoder/ms-marco-MiniLM-L6-v2", device="cpu", max_length=512)
    return app.state.reranker.predict([(request.query, text) for text in request.texts]).tolist()

# TECHNICAL OVERVIEW
#
# Responsibility
# Runs the retrieval sidecar used by the Java backend.
#
# How the file fits into FinGuard
# FastAPI loads a sentence transformer and a
# cross-encoder once at startup, then exposes health,
# normalized embedding and passage-reranking endpoints.
#
# Why the boundary exists
# Java needs access to the Python embedding and ranking
# models through a small HTTP service.
#
# Execution and data flow
# The Python sidecar exposes small HTTP endpoints for
# workspace model health, text embeddings and
# cross-encoder scores. The encoder generates vectors
# that PostgreSQL can compare; reranking returns a score
# for each candidate supplied by Java.
#
# Design reasoning and trade-offs
# This boundary isolates Python model dependencies from
# Java. Embedding dimensions and response order must
# stay consistent with the database and client.
#
# First place to read
# Load the embedding model once so requests can reuse
# it.
#
# Second place to read
# Reranking compares each candidate jointly with the
# query.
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


# What this does: Runs the retrieval sidecar used by the Java backend.
# How it works: FastAPI loads a sentence transformer and a cross-encoder once at startup, then exposes health, normalized embedding and passage-reranking endpoints.

# Why this file is needed: Java needs access to the Python embedding and ranking models through a small HTTP service.

# Beginner explanation: The service takes text, turns it into lists of numbers for search and scores how closely passages match a question.
