-- Provisional UC10/11 policy selected by the implementation team under the user's delegation.
-- New bookings snapshot 24 free hours and a 20% late-cancellation fee by default.
INSERT INTO hotel.room_cancellation_policies(room_type_id,free_before_hours,late_fee_percent)
SELECT id,24,20.00 FROM hotel.room_types WHERE deleted_at IS NULL
ON CONFLICT (room_type_id) DO NOTHING;

-- Do not retroactively impose fees on active bookings that predate policy snapshots.
UPDATE hotel.reservation_details d
SET free_cancel_hours=0,cancellation_fee_percent=0
FROM hotel.reservations r
WHERE r.id=d.reservation_id
  AND r.status IN ('PENDING_PAYMENT','CONFIRMED')
  AND d.free_cancel_hours IS NULL;

CREATE FUNCTION hotel.default_room_cancellation_policy() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO hotel.room_cancellation_policies(room_type_id,free_before_hours,late_fee_percent)
 VALUES(NEW.id,24,20.00) ON CONFLICT (room_type_id) DO NOTHING;
 RETURN NEW;
END $$;
CREATE TRIGGER default_room_cancellation_policy AFTER INSERT ON hotel.room_types
 FOR EACH ROW EXECUTE FUNCTION hotel.default_room_cancellation_policy();
