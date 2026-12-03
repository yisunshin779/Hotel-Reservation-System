-- OC-20.02 / UC20: RoomType.noShowFeeRule from the UC20 class diagram.
-- Decision D-2026-12-03-01 (confirmed by the user on 03/12/2026):
--  * the rule is a number N of first booked nights; the fee of a line is the sum of its first
--    min(N, nights) booked nightly prices times the rooms booked that night;
--  * a reservation with several room types adds the fee of each line, each with its own rule;
--  * the rule is copied onto the reservation line when the line is booked, so a later change by the
--    Admin only affects reservations made afterwards.
-- No policy row (and every existing line, whose snapshot stays NULL) means the default fixed by the
-- report: the booked first night. This is separate from room_cancellation_policies (UC10/11).
CREATE TABLE hotel.room_no_show_policies (
 room_type_id bigint PRIMARY KEY REFERENCES hotel.room_types(id),
 fee_nights integer NOT NULL CHECK(fee_nights BETWEEN 1 AND 365),
 updated_by bigint REFERENCES hotel.users(id),
 updated_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

ALTER TABLE hotel.reservation_details ADD COLUMN no_show_fee_nights integer
 CHECK(no_show_fee_nights BETWEEN 1 AND 365);

-- An explicit value (a same-type reservation change keeping the booked rule) is left as given.
CREATE FUNCTION hotel.snapshot_no_show_policy() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.no_show_fee_nights IS NULL THEN
  SELECT fee_nights INTO NEW.no_show_fee_nights FROM hotel.room_no_show_policies WHERE room_type_id=NEW.room_type_id;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER snapshot_no_show_policy BEFORE INSERT ON hotel.reservation_details
 FOR EACH ROW EXECUTE FUNCTION hotel.snapshot_no_show_policy();
