"""Create a fictional demo account history and one unusual transfer through the API."""
import argparse
from datetime import datetime, timedelta, timezone
import json
import os
from secrets import randbelow
from urllib.request import Request, urlopen


def run(url, email, password):
    token = None

    def post(path, payload):
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        request = Request(url + "/api/v1" + path, data=json.dumps(payload).encode(), headers=headers)
        with urlopen(request, timeout=90) as response:
            return json.load(response)

    token = post("/auth/login", {"email": email, "password": password})["accessToken"]
    request = Request(url + "/api/v1/auth/me", headers={"Authorization": "Bearer " + token})
    with urlopen(request, timeout=15) as response:
        owner = json.load(response)["id"]
    # Seed the synthetic policy through the application's normal ingestion path.
    post("/documents/demo", {})
    # Demo accounts use fictional numbers, with separate account records on each run.
    def demo_account():
        return post("/accounts", {"ownerId": owner, "bankAccountNumber": f"000000{randbelow(10**12):012d}"})

    source_account = demo_account()
    source = source_account["id"]
    usual = demo_account()["id"]
    unusual = demo_account()["id"]
    now = datetime.now(timezone.utc)
    baseline = now.replace(hour=12, minute=0, second=0, microsecond=0)

    def record(amount, beneficiary, location, time):
        return post("/transactions", {"accountId": source, "transaction": {
            "amount": amount, "currency": "INR", "beneficiaryId": beneficiary,
            "location": location, "occurredAt": time.isoformat()
        }})

    for days, amount in enumerate((4300, 3600, 4100, 4700, 3900, 4400), 1):
        record(amount, usual, "Mumbai", baseline - timedelta(days=days))
    # A larger transfer gives the scoring pipeline a distinctive test example.
    candidate = record(450000, unusual, "Delhi", now - timedelta(seconds=5))
    print("Source bank account:", source_account["bankAccountNumber"])
    print("Unusual transaction:", candidate["id"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--url", default="http://localhost:5173")
    args = parser.parse_args()
    run(args.url, os.environ.get("ADMIN_EMAIL", "admin@example.test"), os.environ["ADMIN_PASSWORD"])

# TECHNICAL OVERVIEW
#
# Responsibility
# Seeds a reproducible synthetic case for a demo.
#
# How the file fits into FinGuard
# It signs in to the API, seeds the fictional policy,
# creates accounts and records earlier transfers
# followed by an unusually large one.
#
# Why the boundary exists
# A new environment needs safe examples for testing
# scoring and investigation.
#
# Execution and data flow
# The script signs in, obtains the account owner, loads
# a synthetic policy and records ordinary account
# history plus an unusual payment. It prints IDs
# suitable for following the flow in the dashboard.
#
# Design reasoning and trade-offs
# Using the public API exercises validation and outbox
# creation as real requests do. Re-running can add
# another synthetic batch, so use an appropriate test
# database.
#
# First place to read
# Seed the synthetic policy through the application's
# normal ingestion path.
#
# Second place to read
# A larger transfer gives the scoring pipeline a
# distinctive test example.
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


# What this does: Seeds a reproducible synthetic case for a demo.
# How it works: It signs in to the API, seeds the fictional policy, creates accounts and records earlier transfers followed by an unusually large one.

# Why this file is needed: A new environment needs safe examples for testing scoring and investigation.

# Beginner explanation: The script signs in and sends made-up accounts, transfers and policy data through the same API used by the dashboard.
