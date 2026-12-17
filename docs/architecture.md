# FinGuard architecture

```mermaid
flowchart LR
    UI[React workspace] --> API[Spring Boot REST and JWT]
    API --> DB[(PostgreSQL and pgvector)]
    DB --> Jobs[PostgreSQL scoring and case jobs]
    Jobs --> Scoring[Java ONNX scoring]
    Scoring --> Jobs
    Jobs --> Cases[Case creation]
    Cases --> DB
    DB --> Worker[Independent investigation worker]
    Worker --> Graph[Bounded PostgreSQL graph]
    Worker --> Retrieval[Vector search and full-text RRF]
    Retrieval --> Models[MiniLM embedding and cross-encoder]
    Worker --> AI[Optional Spring AI investigator and critic]
    Worker --> DB
    UI --> Audit[Platform admin decisions]
    Audit --> DB
```

Transaction creation and its scoring job commit together. The job worker claims due rows with PostgreSQL FOR UPDATE SKIP LOCKED. Expired claims can be recovered. Scoring locks the transaction and persists one ONNX result. A high-risk result queues case creation in the same commit. The job worker commits completion with the result or case, and each job gets up to four failed attempts with backoff. Exhausted jobs remain in PostgreSQL for inspection. The separate investigation worker retains its existing lease and retry policy and runs retrieval or chat outside the database transaction.

Document versions keep independent chunks, SHA-256 hashes, page metadata, scope, and effective date. Evidence search and investigations default to exact vector search. The evaluation also exercises PostgreSQL full-text search, reciprocal rank fusion, and cross-encoder reranking. The cross-encoder loads when a request explicitly selects reranking. PDF ingestion requires extractable text.

The relationship service traverses bounded explicit and transfer-derived edges. The transaction network includes score risk on related transactions. For a selected beneficiary, a separate aggregate covers recorded transfers strictly before the subject occurrence time and at most 30 days earlier. It returns repeat transfers by the source, distinct senders and the number of already-scored high-risk transfers. Investigation reports save these numbers with the subject transaction and make them available to the model as cited transaction evidence. An event processed later can still change the outcomes visible to a future investigation, so the report snapshot matters when reproducing historical review.

## Data model

```mermaid
erDiagram
    APP_USERS ||--o{ ACCOUNTS : owns
    ACCOUNTS ||--o{ TRANSACTIONS : originates
    ACCOUNTS o|--o{ TRANSACTIONS : receives
    ACCOUNTS ||--o{ ACCOUNT_RELATIONSHIPS : links
    TRANSACTIONS ||--o| ANOMALY_RESULTS : produces
    ANOMALY_RESULTS ||--o| INVESTIGATIONS : opens
    INVESTIGATIONS ||--o{ INVESTIGATION_HISTORY : records
    DOCUMENTS ||--o{ DOCUMENT_CHUNKS : contains
```

## Human review

The investigator sees bounded evidence assembled by the application. Only supplied evidence IDs can satisfy citation validation. The critic checks semantic support separately. Auditors control the final state, and transitions append a history row. Evidence-only mode is available when no chat provider is configured.

The provider sees case-local citation aliases and an allowlisted evidence projection. The worker validates model JSON and restores persisted citation IDs before saving supported findings. A rejected draft is replaced by application-generated factual observations. See [LLM security](llm-security.md) for the runtime controls and provider configuration.

## Operations

Grafana charts HTTP p50/p95, PostgreSQL pending and failed job counts, scoring throughput by risk, investigation attempt p95 by outcome, and provider-reported chat tokens. Investigation timing covers one claimed attempt, excluding queue wait and human review. Request histogram percentiles are estimates. The chat token series depends on provider usage metadata and appears after a chat call.
