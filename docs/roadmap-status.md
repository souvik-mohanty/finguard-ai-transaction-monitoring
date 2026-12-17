# FinGuard AI roadmap audit

Historical review. The current application uses PostgreSQL jobs for scoring and case creation. See architecture.md for the current flow.

Reviewed against the supplied 45-day plan on December 7, 2026. The live verification used the Windows launcher with local PostgreSQL and Kafka. The portfolio deliverable is a runnable transaction-to-audit demo with a documented Docker Compose alternative.

| Roadmap phase | Status and evidence |
| --- | --- |
| 1. Backend foundation | Implemented. Java 21 and Spring Boot, versioned Flyway migrations, validated transaction CRUD, pagination and filters, JWT roles and shared error responses. The local flow and CI workflow files are present. GitHub publication could not be verified from this checkout. |
| 2. ML and ONNX | Implemented. The external card benchmark validates columns and reports class distribution and summary statistics. A synthetic feature contract trains the deployed Isolation Forest. The metadata contains holdout metrics, threshold, rule baseline and artifact digest. Export parity and the six-sample live Java comparison were measured. |
| 3. Kafka | Implemented. Topics, durable outbox, record acknowledgments, transient retries, dead-letter topics and database idempotency. Two duplicate deliveries on each of the scoring and case topics preserved the existing score and approved case in a local replay exercise. |
| 4. Regulatory RAG | Implemented for extractable PDFs and synthetic evidence. The public-source catalog was verified. PostgreSQL stores source metadata and 384-dimensional MiniLM embeddings, applies scope and effective-date filters, and supports lexical, vector, hybrid and reranked retrieval. Real bank PDFs require a separate applicability and version decision before upload. |
| 5. Graph and investigation | Implemented. PostgreSQL account and beneficiary edges support bounded traversal, 30-day repeat-transfer and shared-beneficiary counts, and related transaction risk. Spring AI investigator and critic use application-provided evidence, citation validation and bounded revision. The durable job and reviewer authorization keep processing distinct from the audit decision. |
| 6. React | Implemented. Protected login, dashboard trends and counts, paginated transaction monitoring, evidence and case views, and an auditor queue with decisions and history. Relationships are shown as a bounded connection list with beneficiary activity and linked high-risk transactions. |
| 7. Testing | Verified on the Windows stack. Seven Java tests and two Python tests passed. Both Playwright workflows passed against real PostgreSQL and Kafka. A separate evidence-only launch confirmed that a high-risk transaction collects policy excerpts and enters manual review with chat disabled. The Docker-backed Java migration test was skipped because the daemon was stopped. The running local stack exercised Flyway and pgvector without Docker. |
| 8. Deployment and presentation | Local deployment verified. Compose configuration validated and GitHub Actions defines a containerized integration run. Public hosting was not provisioned. Local video, screenshots, architecture and ER diagrams, API reference and benchmark notes are available. |

## Implementation choices

- The roadmap allows a smaller embedding model. FinGuard uses all-MiniLM-L6-v2 with pgvector exact cosine search and a MiniLM cross-encoder. HNSW remains dependent on measured index needs.
- The application collects all evidence before asking chat. Investigator and critic are bounded roles. The worker claims persisted jobs, and investigation Kafka topics broadcast status. Reports store findings and references in JSONB, and review actions append history in PostgreSQL.
- The local fallback covers the roadmap's deployment option. Neo4j, an MCP server, a schema registry, Kubernetes, and challenger model or drift infrastructure remain optional extensions.

## Portfolio materials

- [Recorded local demo](demo/finguard-local-demo.webm) and screenshots for the [dashboard](demo/01-dashboard.png), [transaction](demo/02-transaction.png), [investigation](demo/03-investigation.png), and [audit history](demo/04-audit-history.png). The video uses synthetic data and the scripted chat fixture.
- [Architecture and data model](architecture.md), [API and launch instructions](../README.md), and [measured experiments](evaluation.md).
- [Plain-text project overview](../interview/07-project-overview-and-flow.txt) and [interview questions on the roadmap work](../interview/08-roadmap-and-evaluation.txt).
