-- UC29: history is append-only. No retention deletion job is introduced.
CREATE FUNCTION hotel.reject_audit_mutation() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'Audit history is append-only' USING ERRCODE='55000';
END;
$$;
CREATE TRIGGER guard_audit_history BEFORE UPDATE OR DELETE OR TRUNCATE ON hotel.audit_logs
  FOR EACH STATEMENT EXECUTE FUNCTION hotel.reject_audit_mutation();
CREATE TRIGGER guard_account_audit_history BEFORE UPDATE OR DELETE OR TRUNCATE ON hotel.account_audit_logs
  FOR EACH STATEMENT EXECUTE FUNCTION hotel.reject_audit_mutation();
REVOKE UPDATE, DELETE, TRUNCATE ON hotel.audit_logs, hotel.account_audit_logs FROM PUBLIC;
CREATE INDEX idx_account_audit_time ON hotel.account_audit_logs(recorded_at DESC);
