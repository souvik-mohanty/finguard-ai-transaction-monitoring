ALTER TABLE transactions
    ADD COLUMN beneficiary_id UUID REFERENCES accounts(id),
    ADD COLUMN location VARCHAR(80),
    ADD CONSTRAINT no_self_transfer CHECK (beneficiary_id IS NULL OR beneficiary_id <> account_id);
CREATE INDEX transactions_beneficiary_idx ON transactions(beneficiary_id, occurred_at DESC)
    WHERE beneficiary_id IS NOT NULL;
