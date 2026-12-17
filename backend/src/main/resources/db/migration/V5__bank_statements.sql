-- Existing synthetic accounts retain their UUIDs and can be linked to a real number later.
ALTER TABLE accounts ADD COLUMN bank_account_number VARCHAR(34)
    CHECK (bank_account_number ~ '^[0-9]{6,34}$');
ALTER TABLE accounts ADD CONSTRAINT accounts_owner_bank_number_key UNIQUE (owner_id, bank_account_number);

-- Statement metadata stays on the transaction so the score uses the normal outbox pipeline.
ALTER TABLE transactions
    ADD COLUMN statement_direction VARCHAR(6) CHECK (statement_direction IN ('DEBIT', 'CREDIT')),
    ADD COLUMN statement_description VARCHAR(240),
    ADD COLUMN statement_reference VARCHAR(120),
    ADD COLUMN statement_key VARCHAR(64),
    ADD CONSTRAINT transactions_statement_key UNIQUE (account_id, statement_key);
