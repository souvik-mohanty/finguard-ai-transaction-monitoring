-- Older manually recorded links have no reliable timestamp and are excluded from replays.
ALTER TABLE account_relationships ADD COLUMN recorded_at TIMESTAMPTZ;
ALTER TABLE account_relationships ALTER COLUMN recorded_at SET DEFAULT CURRENT_TIMESTAMP;

-- The repository's fictional demo policy has a known effective date.
UPDATE documents SET effective_date = DATE '2020-01-01'
WHERE title = 'Synthetic transaction monitoring policy' AND version = '1'
  AND scope = 'Synthetic demo only' AND effective_date IS NULL;
CREATE INDEX documents_policy_revision_idx ON documents (title, scope, effective_date, version);
