# FinGuard LLM security

FinGuard treats uploaded policy text, investigator drafts and critic verdicts as untrusted input. The application owns authorization and case state. The model proposes findings, and the auditor retains responsibility for the decision.

## Runtime controls

| Principle | Enforcement |
| --- | --- |
| Prompt injection | Evidence excerpts are supplied as data in the user message. Instructions stay in the system message. Review feedback is selected from application-defined messages. Retrieved text and model replies cannot change the worker's tools or permissions. |
| Data minimization and sensitive-data handling | The chat request selects transaction facts, up to eight historical rows, aggregate relationship information and up to four short policy excerpts. Citation aliases replace stored UUIDs. Raw feature snapshots, account IDs, policy URLs and original PDFs stay out of the chat request. Excerpt filtering masks common emails, URLs, UUIDs, labelled secrets and long numeric IDs. Exact amounts and dates still go to the selected chat provider. |
| Model and dependency supply chain | The Java scorer verifies the ONNX artifact digest and feature contract. The repository pins application and retrieval dependencies and runs integration checks. Deployment owners control provider selection, dependency updates, image and model provenance, and vulnerability review. |
| Evidence poisoning and provenance | Document upload requires an administrator. The application retains source hashes, versions and page references and applies effective-date filters. Set `INVESTIGATION_POLICY_SCOPE` to scope automatic retrieval to the applicable library. Uploaded policies still require provenance and applicability review. |
| Output handling | Drafts and verdicts must be bounded JSON with expected fields and actual JSON types. Unknown fields, repeated keys, extra JSON, unsafe text and invented citation aliases fail validation. The application restores stored IDs after validation and the browser renders report text as text. Failed verification stores the factual fallback for manual review. |
| Least privilege and human control | The chat client receives no tool callbacks and internal tool execution is disabled. It cannot query PostgreSQL, fetch URLs, issue an audit decision or make a payment. Only the authorized reviewer route can make a human decision. |
| System instruction protection | Prompts exclude credentials and connection details. Prompt and completion content logging is disabled in the Spring AI configuration. Operational metrics record counts and timing. The security boundary lives in code even if model instructions become visible. |
| Vector search boundaries | Application queries filter eligible policy chunks by effective date and any selected scope before ranking. Embeddings are stored with the source versions. This demo uses a shared evidence library and does not implement tenant-level vector isolation. |
| Grounding and misinformation | The application checks citation identity, the critic checks semantic support, and the auditor can compare the claims with the original evidence. A supported verdict means the critic reported support. Human review is still required. |
| Resource limits | Requests use bounded context and excerpt lengths, bounded completion tokens and JSON text lengths, provider timeouts, three drafting rounds, and the existing durable retry budget. The asynchronous worker keeps provider latency away from transaction intake. Production quotas for tenants, provider spending and upload rate belong at deployment boundaries. |

## Provider and data boundaries

- The default Compose setup runs evidence-only. The Windows Ollama profile uses loopback. A remote chat service requires `LLM_ALLOW_REMOTE=true` and an HTTPS base URL. The Compose test profile explicitly enables its isolated chat fixture.
- Keep the HTTP client and retrieval service on an approved network. The provider setting is an application configuration guard. Use deployment egress restrictions, provider retention settings, access logging and a secrets manager for production.
- Excerpt redaction is pattern-based. It can miss names, contextual identifiers, obfuscated text and other confidential content. Review documents and approve providers for the actual classification of the data. Use fictional documents and transactions for the portfolio demo.
- Database evidence and its report snapshots still require normal confidentiality, access and retention controls. The new controls apply to future model calls; historic reports retain their existing citations and content.

The control mapping follows the [OWASP Top 10 for LLM Applications](https://genai.owasp.org/llm-top-10/).
