-- Keep historical actor IDs intact while revoking sign-in for the retired role.
ALTER TABLE app_users DROP CONSTRAINT app_users_role_check;
UPDATE app_users SET role = 'DISABLED' WHERE role = 'AUDITOR';
ALTER TABLE app_users ADD CONSTRAINT app_users_role_check
    CHECK (role IN ('ADMIN', 'OWNER', 'DISABLED'));

-- Owner-scoped account lookup and transaction pagination both use this key.
CREATE INDEX accounts_owner_id_idx ON accounts (owner_id);
