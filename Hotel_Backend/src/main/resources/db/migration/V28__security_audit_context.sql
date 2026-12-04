-- An unsuccessful login need not identify an existing account. Never invent an actor.
ALTER TABLE hotel.account_audit_logs ALTER COLUMN target_account_id DROP NOT NULL;
ALTER TABLE hotel.account_audit_logs ADD COLUMN ip inet;
