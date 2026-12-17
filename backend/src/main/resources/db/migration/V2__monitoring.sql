CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE outbox (
    id UUID PRIMARY KEY,
    topic TEXT NOT NULL,
    aggregate_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ
);
CREATE INDEX outbox_pending_idx ON outbox(created_at) WHERE published_at IS NULL;

CREATE TABLE anomaly_results (
    transaction_id UUID PRIMARY KEY REFERENCES transactions(id),
    score DOUBLE PRECISION NOT NULL,
    risk TEXT NOT NULL CHECK (risk IN ('HIGH', 'NORMAL')),
    model_version TEXT NOT NULL,
    features JSONB NOT NULL,
    scored_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE documents (
    id UUID PRIMARY KEY,
    title TEXT NOT NULL,
    scope TEXT NOT NULL,
    version TEXT NOT NULL,
    source_url TEXT,
    effective_date DATE,
    content_hash CHAR(64) NOT NULL,
    original_pdf BYTEA,
    UNIQUE(title, version)
);
CREATE TABLE document_chunks (
    id UUID PRIMARY KEY,
    document_id UUID NOT NULL REFERENCES documents(id),
    page_number INTEGER NOT NULL,
    chunk_index INTEGER NOT NULL,
    content TEXT NOT NULL,
    embedding VECTOR(384) NOT NULL,
    terms TSVECTOR GENERATED ALWAYS AS (to_tsvector('english', content)) STORED,
    UNIQUE(document_id, page_number, chunk_index)
);
CREATE INDEX document_chunks_terms_idx ON document_chunks USING GIN(terms);

CREATE TABLE account_relationships (
    source_id UUID NOT NULL REFERENCES accounts(id),
    destination_id UUID NOT NULL REFERENCES accounts(id),
    kind TEXT NOT NULL,
    PRIMARY KEY(source_id, destination_id, kind),
    CHECK (source_id <> destination_id)
);
CREATE INDEX account_relationships_destination_idx ON account_relationships(destination_id);

CREATE TABLE investigations (
    id UUID PRIMARY KEY,
    transaction_id UUID NOT NULL UNIQUE REFERENCES anomaly_results(transaction_id),
    status TEXT NOT NULL CHECK (status IN ('CREATED','EVIDENCE_GATHERING','INVESTIGATING',
      'VERIFYING','NEEDS_REVISION','PENDING_REVIEW','MANUAL_REVIEW','APPROVED','REJECTED',
      'ESCALATED','EVIDENCE_REQUESTED')),
    report JSONB,
    attempts INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lease UUID,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX investigations_queue_idx ON investigations(available_at, status);
CREATE TABLE investigation_history (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    investigation_id UUID NOT NULL REFERENCES investigations(id),
    actor UUID REFERENCES app_users(id),
    status TEXT NOT NULL,
    note TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX investigation_history_case_idx ON investigation_history(investigation_id,id);
