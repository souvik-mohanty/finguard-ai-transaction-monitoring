"""Evaluate a configured chat model on hand-labelled fictional evidence."""
import argparse
import json
import os
from pathlib import Path
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]


# Run the same labelled examples through the configured critic.
def evaluate(url, model, fixtures, api_key):
    prompt = (ROOT / "backend/src/main/resources/investigation-critic.txt").read_text(encoding="utf-8")
    prompt += "\nReturn only a JSON object with boolean supported and string reason."
    supported = [row for row in fixtures if row["supported"]]
    unsupported = [row for row in fixtures if not row["supported"]]
    if not supported or not unsupported:
        raise ValueError("Expected both supported and unsupported examples")
    valid = accepted_supported = rejected_unsupported = 0
    for row in fixtures:
        payload = {
            "model": model, "temperature": 0,
            "messages": [
                {"role": "system", "content": prompt},
                {"role": "user", "content": json.dumps({"summary": row["summary"], "claims": row["claims"]})},
            ],
        }
        headers = {"Content-Type": "application/json"}
        if api_key:
            headers["Authorization"] = "Bearer " + api_key
        request = Request(url.rstrip("/") + "/v1/chat/completions",
                          data=json.dumps(payload).encode(), headers=headers)
        with urlopen(request, timeout=120) as response:
            output = json.load(response)["choices"][0]["message"]["content"]
        try:
            # Measure semantic judgements separately from whether the model returned parseable JSON.
            verdict = json.loads(output)
        except (TypeError, ValueError):
            verdict = {}
        if (not isinstance(verdict, dict) or type(verdict.get("supported")) is not bool
                or not isinstance(verdict.get("reason"), str)):
            print(f'{row["id"]}: invalid structured verdict')
            continue
        valid += 1
        accepted_supported += row["supported"] and verdict["supported"]
        rejected_unsupported += not row["supported"] and not verdict["supported"]
        print(f'{row["id"]}: expected={row["supported"]}, observed={verdict["supported"]}')
    print(f"Structured verdicts: {valid}/{len(fixtures)}")
    print(f"Supported claims accepted: {accepted_supported}/{len(supported)}")
    print(f"Unsupported claims rejected: {rejected_unsupported}/{len(unsupported)}")
    print(f"Unsupported claims rejected without verification: 0/{len(unsupported)} (accept-all baseline)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", default="http://127.0.0.1:11435")
    parser.add_argument("--model", default="qwen2.5:3b")
    parser.add_argument("--fixtures", type=Path, default=ROOT / "docs/critic-golden.jsonl")
    args = parser.parse_args()
    rows = [json.loads(line) for line in args.fixtures.read_text(encoding="utf-8").splitlines() if line.strip()]
    evaluate(args.url, args.model, rows, os.environ.get("LLM_API_KEY"))

# TECHNICAL OVERVIEW
#
# Responsibility
# Measures how a chat model judges labelled supported
# and unsupported claims.
#
# How the file fits into FinGuard
# It sends synthetic examples with the application's
# critic instructions to an OpenAI-compatible endpoint,
# checks response structure and reports acceptance and
# rejection counts.
#
# Why the boundary exists
# The reviewer model needs a repeatable check against
# labelled examples.
#
# Execution and data flow
# This evaluator sends labelled claims and their
# evidence through the shared critic instructions and
# reports verdict quality and parseability. A trivial
# baseline gives a comparison point.
#
# Design reasoning and trade-offs
# The labels are a small, inspectable reference for
# groundedness regressions. Model, prompt and evidence
# versions matter when comparing different runs.
#
# First place to read
# Run the same labelled examples through the configured
# critic.
#
# Second place to read
# Measure semantic judgements separately from whether
# the model returned parseable JSON.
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


# What this does: Measures how a chat model judges labelled supported and unsupported claims.
# How it works: It sends synthetic examples with the application's critic instructions to an OpenAI-compatible endpoint, checks response structure and reports acceptance and rejection counts.

# Why this file is needed: The reviewer model needs a repeatable check against labelled examples.

# Beginner explanation: The script gives the critic examples of well-supported and unsupported claims, then checks how its decisions compare with the labels.
