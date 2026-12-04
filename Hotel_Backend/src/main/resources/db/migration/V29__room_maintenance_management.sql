-- Existing starts_on/ends_on remain half-open. The UC23 API exposes an inclusive end date.
ALTER TABLE hotel.room_maintenance ADD COLUMN version integer NOT NULL DEFAULT 0 CHECK(version>=0);
ALTER TABLE hotel.room_maintenance ADD COLUMN started_at timestamptz;
ALTER TABLE hotel.room_maintenance ADD COLUMN closed_by bigint REFERENCES hotel.users(id);
ALTER TABLE hotel.room_maintenance ADD COLUMN close_kind varchar(12) CHECK(close_kind IN ('EARLY','EXPIRED'));
CREATE FUNCTION hotel.guard_maintenance_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN RAISE EXCEPTION 'Maintenance history cannot be deleted' USING ERRCODE='55000'; END IF;
 IF NOT OLD.active OR (NEW.room_id,NEW.starts_on,NEW.ends_on,NEW.reason,NEW.created_by,NEW.created_at)
   IS DISTINCT FROM (OLD.room_id,OLD.starts_on,OLD.ends_on,OLD.reason,OLD.created_by,OLD.created_at)
   OR NEW.version<>OLD.version+1
   OR (OLD.started_at IS NOT NULL AND NEW.started_at IS DISTINCT FROM OLD.started_at)
 THEN RAISE EXCEPTION 'Maintenance history is immutable' USING ERRCODE='55000'; END IF;
 IF NEW.active THEN
   IF OLD.started_at IS NOT NULL OR NEW.started_at IS NULL OR NEW.closed_at IS NOT NULL OR NEW.close_kind IS NOT NULL OR NEW.closed_by IS NOT NULL
   THEN RAISE EXCEPTION 'Invalid maintenance activation' USING ERRCODE='55000'; END IF;
 ELSE
   IF NEW.closed_at IS NULL OR NEW.close_kind IS NULL OR (NEW.close_kind='EARLY' AND NEW.closed_by IS NULL)
   THEN RAISE EXCEPTION 'Closing maintenance needs a closing context' USING ERRCODE='55000'; END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_maintenance_history BEFORE UPDATE OR DELETE ON hotel.room_maintenance
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_maintenance_history();
