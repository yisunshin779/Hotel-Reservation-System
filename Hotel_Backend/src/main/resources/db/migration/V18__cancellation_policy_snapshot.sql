-- Provisional UC10/11 policy representation, recorded for business review.
-- No fee or free window is assumed. Existing reservations remain unconfigured.
CREATE TABLE hotel.room_cancellation_policies (
 room_type_id bigint PRIMARY KEY REFERENCES hotel.room_types(id),
 free_before_hours integer NOT NULL CHECK(free_before_hours >= 0),
 late_fee_percent numeric(5,2) NOT NULL CHECK(late_fee_percent BETWEEN 0 AND 100),
 updated_by bigint REFERENCES hotel.users(id),
 updated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
ALTER TABLE hotel.reservation_details ADD COLUMN free_cancel_hours integer CHECK(free_cancel_hours >= 0);
ALTER TABLE hotel.reservation_details ADD COLUMN cancellation_fee_percent numeric(5,2)
 CHECK(cancellation_fee_percent BETWEEN 0 AND 100);
ALTER TABLE hotel.reservation_details ADD CONSTRAINT cancellation_snapshot_complete
 CHECK((free_cancel_hours IS NULL)=(cancellation_fee_percent IS NULL));
CREATE FUNCTION hotel.snapshot_cancellation_policy() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 SELECT free_before_hours,late_fee_percent INTO NEW.free_cancel_hours,NEW.cancellation_fee_percent
 FROM hotel.room_cancellation_policies WHERE room_type_id=NEW.room_type_id;
 RETURN NEW;
END $$;
CREATE TRIGGER snapshot_cancellation_policy BEFORE INSERT ON hotel.reservation_details
 FOR EACH ROW EXECUTE FUNCTION hotel.snapshot_cancellation_policy();
