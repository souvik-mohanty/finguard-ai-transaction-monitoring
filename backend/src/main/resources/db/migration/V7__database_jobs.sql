CREATE TABLE transaction_jobs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    kind TEXT NOT NULL CHECK (kind IN ('SCORE', 'OPEN_CASE')),
    transaction_id UUID NOT NULL REFERENCES transactions(id),
    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lease UUID,
    failures INTEGER NOT NULL DEFAULT 0 CHECK (failures >= 0),
    completed_at TIMESTAMPTZ,
    failed_at TIMESTAMPTZ,
    UNIQUE (kind, transaction_id)
);
CREATE INDEX transaction_jobs_ready_idx ON transaction_jobs(available_at, id)
    WHERE completed_at IS NULL AND failed_at IS NULL;

-- Recover work from domain state even when a legacy event left the outbox
-- before its consumer recorded a result.
INSERT INTO transaction_jobs(kind, transaction_id)
SELECT 'SCORE', t.id FROM transactions t
WHERE t.status = 'RECORDED'
  AND NOT EXISTS (SELECT 1 FROM anomaly_results r WHERE r.transaction_id = t.id)
ORDER BY t.occurred_at, t.id;

INSERT INTO transaction_jobs(kind, transaction_id)
SELECT 'OPEN_CASE', r.transaction_id FROM anomaly_results r
WHERE r.risk = 'HIGH'
  AND NOT EXISTS (SELECT 1 FROM investigations i WHERE i.transaction_id = r.transaction_id)
ORDER BY r.scored_at, r.transaction_id;
