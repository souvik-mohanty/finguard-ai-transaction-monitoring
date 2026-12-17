# FinGuard architecture

```mermaid
flowchart LR
    UI[React workspace] --> API[Spring Boot REST and JWT]
    API --> DB[(PostgreSQL and pgvector)]
    DB --> Outbox[Transactional outbox]
    Outbox --> Kafka[Kafka]
    Kafka --> Scoring[Java ONNX scoring]
    Scoring --> DB
    Kafka --> Queue[Case scheduler]
    Queue --> DB
    DB --> Worker[Independent investigation worker]
    Worker --> Graph[Bounded PostgreSQL graph]
    Worker --> Retrieval[Vector search and full-text RRF]
    Retrieval --> Models[MiniLM embedding and cross-encoder]
    Worker --> AI[Optional Spring AI investigator and critic]
    Worker --> DB
    UI --> Audit[Auditor decisions]
    Audit --> DB
```

Transaction creation and its outbox event commit together. Delivery is at least once. Scoring locks the transaction and persists one result per transaction. The investigation scheduler uses a separate Kafka consumer and a unique case per score. The worker claims persisted cases with a lease, records state transitions, and releases the database transaction before calling the retrieval or chat providers. Failures retry before the case moves to manual review. Topic consumers retry and publish failed records to partition-matched dead-letter topics.

Document versions keep independent chunks, SHA-256 hashes, page metadata, scope, and effective date. Retrieval offers PostgreSQL full-text search, exact cosine distance, reciprocal rank fusion, and cross-encoder reranking. Exact search is adequate for the demo corpus. Evaluate HNSW against held-out queries before changing the index strategy. PDF ingestion requires extractable text.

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

Grafana charts HTTP p50/p95, Kafka consumer maximum partition lag, scoring throughput by risk, investigation attempt p95 by outcome, and provider-reported chat tokens. Kafka's client lag uses the consumer's current position. Investigation timing covers one claimed attempt, excluding queue wait and human review. Request histogram percentiles are estimates. The chat token series depends on provider usage metadata and appears after a chat call.
