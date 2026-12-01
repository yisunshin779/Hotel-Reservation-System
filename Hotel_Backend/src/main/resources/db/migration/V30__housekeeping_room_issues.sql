CREATE TABLE hotel.room_issues (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 room_id bigint NOT NULL REFERENCES hotel.rooms(id),
 reported_by bigint NOT NULL REFERENCES hotel.users(id),
 room_version integer NOT NULL CHECK(room_version>=0),
 note text NOT NULL CHECK(length(btrim(note))>0),
 reported_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX idx_room_issues_room ON hotel.room_issues(room_id,id);
CREATE FUNCTION hotel.guard_room_issue_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Room issue history is append-only' USING ERRCODE='55000'; END $$;
CREATE TRIGGER guard_room_issue_history BEFORE UPDATE OR DELETE OR TRUNCATE ON hotel.room_issues
 FOR EACH STATEMENT EXECUTE FUNCTION hotel.guard_room_issue_history();
