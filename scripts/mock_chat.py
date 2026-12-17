"""Local OpenAI-compatible fixture for CI or an isolated demo test stack."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os


class ChatFixture(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path != "/health":
            self.send_error(404)
            return
        self.send_response(200)
        self.end_headers()

    # Accept the minimal chat request shape used by the integration workflow.
    def do_POST(self):
        if self.path != "/v1/chat/completions":
            self.send_error(404)
            return
        request = json.loads(self.read_body())
        system = next(message["content"] for message in request["messages"] if message["role"] == "system")
        user = next(message["content"] for message in request["messages"] if message["role"] == "user")
        if user.startswith("Evidence by ID: "):
            context, _ = json.JSONDecoder().raw_decode(user.removeprefix("Evidence by ID: "))
            if next(iter(context.values()))["amount"] == 475001:
                self.send_error(503, "Scripted provider outage")
                return
        if "Review whether every claim" in system:
            supported = "Revision includes transaction facts" in user
            response = dict(supported=supported,
                            reason="Claim matches the supplied score" if supported else "Unsupported wording")
        else:
            evidence_id = next(iter(context))
            if "No verified draft" in user:
                evidence_id = "invented-evidence-id"
            revised = "Unsupported wording" in user
            response = dict(summary="Revision includes transaction facts" if revised else "Review required",
                            findings=[dict(claim="The scoring model assigned risk HIGH.",
                                           evidenceIds=[evidence_id])])
        body = json.dumps(dict(id="fixture", object="chat.completion", created=1, model=request["model"],
                               usage=dict(prompt_tokens=25, completion_tokens=10, total_tokens=35),
                               choices=[dict(index=0, finish_reason="stop",
                                             message=dict(role="assistant", content=json.dumps(response)))])).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        # Return the fixture response in the format expected by the client.
        self.wfile.write(body)

    def read_body(self):
        if self.headers.get("Transfer-Encoding", "").lower() != "chunked":
            return self.rfile.read(int(self.headers["Content-Length"]))
        chunks = []
        while length := int(self.rfile.readline().strip().split(b";", 1)[0], 16):
            chunks.append(self.rfile.read(length))
            self.rfile.read(2)
        return b"".join(chunks)


if __name__ == "__main__":
    address = os.getenv("CHAT_FIXTURE_BIND", "127.0.0.1"), int(os.getenv("CHAT_FIXTURE_PORT", "8091"))
    ThreadingHTTPServer(address, ChatFixture).serve_forever()

# TECHNICAL OVERVIEW
#
# Responsibility
# Provides scripted chat responses for local and CI
# integration tests.
#
# How the file fits into FinGuard
# A small HTTP server returns draft and critic outputs
# that exercise citation rejection and revision, and can
# return a scripted error to test recovery.
#
# Why the boundary exists
# Tests need model responses they can reproduce without
# waiting for a real model.
#
# Execution and data flow
# The mock chat service returns predetermined outputs
# for browser and integration scenarios, including
# controlled revision or failure cases. It lets tests
# repeat the same provider behavior.
#
# Design reasoning and trade-offs
# A fixture verifies app branching and error recovery
# without external latency or nondeterminism. Its output
# is not a measurement of real model quality.
#
# First place to read
# Accept the minimal chat request shape used by the
# integration workflow.
#
# Second place to read
# Return the fixture response in the format expected by
# the client.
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


# What this does: Provides scripted chat responses for local and CI integration tests.
# How it works: A small HTTP server returns draft and critic outputs that exercise citation rejection and revision, and can return a scripted error to test recovery.

# Why this file is needed: Tests need model responses they can reproduce without waiting for a real model.

# Beginner explanation: The script pretends to be a chat server and returns known answers so tests can check how the app reacts.
