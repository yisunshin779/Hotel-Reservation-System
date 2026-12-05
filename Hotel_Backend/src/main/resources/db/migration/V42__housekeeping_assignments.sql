CREATE TABLE hotel.housekeeping_assignments (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    room_id bigint NOT NULL REFERENCES hotel.rooms(id),
    assignee_id bigint NOT NULL REFERENCES hotel.users(id),
    assigned_by bigint NOT NULL REFERENCES hotel.users(id),
    room_version integer NOT NULL,
    assigned_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    started_at timestamptz,
    completed_at timestamptz,
    cancelled_at timestamptz,
    CONSTRAINT housekeeping_assignment_closed_once CHECK (completed_at IS NULL OR cancelled_at IS NULL)
);
CREATE UNIQUE INDEX housekeeping_one_open_assignment_per_room
    ON hotel.housekeeping_assignments(room_id)
    WHERE completed_at IS NULL AND cancelled_at IS NULL;
CREATE INDEX housekeeping_open_assignments_by_staff
    ON hotel.housekeeping_assignments(assignee_id, assigned_at DESC)
    WHERE completed_at IS NULL AND cancelled_at IS NULL;
