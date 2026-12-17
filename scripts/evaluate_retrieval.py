"""Measure Recall@K and MRR with JSONL queries and labelled document title/page pairs."""
import argparse
from hashlib import sha256
import json
import os
from pathlib import Path
from time import perf_counter
from urllib.error import HTTPError
from urllib.request import Request, urlopen
from uuid import uuid4


def seed_corpus(url, corpus, token):
    boundary = uuid4().hex
    for document in corpus:
        fields = {key: document[key] for key in ("title", "version", "scope", "effectiveDate")
                  if document.get(key) is not None}
        pdf = single_page_pdf(document["lines"])
        parts = [
            f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n{value}\r\n'.encode()
            for key, value in fields.items()
        ]
        parts += [
            f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="policy.pdf"\r\n'
            'Content-Type: application/pdf\r\n\r\n'.encode(),
            pdf,
            f"\r\n--{boundary}--\r\n".encode(),
        ]
        upload = Request(url + "/api/v1/documents", data=b"".join(parts), headers={
            "Authorization": "Bearer " + token, "Content-Type": "multipart/form-data; boundary=" + boundary,
        })
        try:
            with urlopen(upload, timeout=90):
                pass
        except HTTPError as error:
            if error.code != 409:
                raise
            with urlopen(Request(url + "/api/v1/documents", headers={
                "Authorization": "Bearer " + token,
            }), timeout=30) as response:
                existing = json.load(response)
            digest = sha256(pdf).hexdigest()
            if not any(item["title"] == fields["title"] and item["version"] == fields["version"]
                       and item["scope"] == fields["scope"] and item["effective_date"] == fields.get("effectiveDate")
                       and item["content_hash"] == digest
                       for item in existing):
                raise


def single_page_pdf(lines):
    def literal(line):
        return line.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")

    text = "BT /F1 11 Tf 48 744 Td 16 TL " + " T* ".join(f"({literal(line)}) Tj" for line in lines) + " ET"
    objects = [
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
        "/Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        f"<< /Length {len(text)} >>\nstream\n{text}\nendstream",
    ]
    pdf = "%PDF-1.4\n"
    offsets = []
    for number, entry in enumerate(objects, 1):
        offsets.append(len(pdf))
        pdf += f"{number} 0 obj\n{entry}\nendobj\n"
    xref = len(pdf)
    entries = "".join(f"{offset:010d} 00000 n \n" for offset in offsets)
    return (pdf + f"xref\n0 6\n0000000000 65535 f \n{entries}"
            f"trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n").encode("ascii")


def evidence_key(source):
    return source["title"], source["pageNumber"], source.get("version")


# Apply the same labelled queries across retrieval modes for a fair comparison.
def evaluate(url, fixtures, k, token):
    results = {}
    for mode in ("keyword", "vector", "hybrid", "rerank"):
        recalls, ranks, timings, top_hits, abstentions, examples = [], [], [], [], [], []
        for row in fixtures:
            # Use expected policy identity and page labels to judge the returned passages.
            expected = {evidence_key(source) for source in row["relevant"]}
            filters = {key: row[key] for key in ("scope", "asOf") if key in row}
            body = json.dumps(dict(query=row["query"], mode=mode, limit=k, **filters)).encode()
            request = Request(url + "/api/v1/rag/search", data=body,
                              headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
            started = perf_counter()
            with urlopen(request, timeout=90) as response:
                passages = json.load(response)
            timings.append((perf_counter() - started) * 1000)
            hits = [expected.intersection((key, (*key[:2], None)))
                    for key in map(evidence_key, passages)]
            examples.append({"query": row["query"], "expected": row["relevant"],
                             "returned": list(map(evidence_key, passages))})
            if not expected:
                abstentions.append(not passages)
                continue
            top_hits.append(bool(hits and hits[0]))
            recalls.append(len(set().union(*hits)) / len(expected))
            ranks.append(next((1 / n for n, match in enumerate(hits, 1) if match), 0))
        def mean(values):
            return sum(values) / len(values) if values else None

        results[mode] = {
            "recall_at_k": mean(recalls), "mrr_at_k": mean(ranks), "correct_policy_page_at_1": mean(top_hits),
            "no_answer_empty_rate": mean(abstentions), "mean_ms": mean(timings),
            "p95_ms": sorted(timings)[int(.95 * (len(timings) - 1) + .999999)], "examples": examples,
        }
        print(mode, {key: value for key, value in results[mode].items() if key != "examples"})
    return results


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("fixtures", type=Path)
    parser.add_argument("--url", default="http://localhost:5173")
    parser.add_argument("--k", type=int, default=5)
    parser.add_argument("--corpus", type=Path, help="Upload a JSON array of fictional PDF fixtures before evaluation")
    args = parser.parse_args()
    fixtures = [json.loads(line) for line in args.fixtures.read_text(encoding="utf-8").splitlines() if line.strip()]
    if not fixtures or not 1 <= args.k <= 20:
        parser.error("Supply at least one fixture and a K between 1 and 20")
    token = os.environ["FINGUARD_TOKEN"]
    if args.corpus:
        seed_corpus(args.url, json.loads(args.corpus.read_text(encoding="utf-8")), token)
    evaluate(args.url, fixtures, args.k, token)

# TECHNICAL OVERVIEW
#
# Responsibility
# Compares retrieval modes on labelled queries.
#
# How the file fits into FinGuard
# It can upload a fictional PDF corpus, then runs each
# query under each mode and calculates Recall@K,
# reciprocal rank and request time against saved source
# labels.
#
# Why the boundary exists
# Retrieval changes need a repeatable comparison against
# expected policy passages.
#
# Execution and data flow
# The script reads labelled retrieval cases and
# evaluates search responses with ranking metrics. A
# benchmark mode can ingest a synthetic policy corpus
# and exercise version, scope and date filters.
#
# Design reasoning and trade-offs
# Comparable query sets separate ranking changes from
# corpus changes. Small synthetic datasets highlight
# workflow correctness and do not establish relevance
# across real banking policies.
#
# First place to read
# Apply the same labelled queries across retrieval modes
# for a fair comparison.
#
# Second place to read
# Use expected policy identity and page labels to judge
# the returned passages.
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


# What this does: Compares retrieval modes on labelled queries.
# How it works: It can upload a fictional PDF corpus, then runs each query under each mode and calculates Recall@K, reciprocal rank and request time against saved source labels.

# Why this file is needed: Retrieval changes need a repeatable comparison against expected policy passages.

# Beginner explanation: The script asks the same questions using different search modes and checks where the correct passages appear in the results.
