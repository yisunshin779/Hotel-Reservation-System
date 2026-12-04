-- UC10 changes keep the original discount entitlement and the original hold request intact.
ALTER TABLE hotel.reservations ADD COLUMN original_discount_amount numeric(14,2);
UPDATE hotel.reservations SET original_discount_amount=discount_amount;
ALTER TABLE hotel.reservations ALTER COLUMN original_discount_amount SET NOT NULL;
ALTER TABLE hotel.reservations ADD CONSTRAINT original_discount_nonnegative CHECK(original_discount_amount>=0);
CREATE FUNCTION hotel.guard_original_discount() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='INSERT' THEN NEW.original_discount_amount:=NEW.discount_amount;
 ELSIF NEW.original_discount_amount IS DISTINCT FROM OLD.original_discount_amount THEN
  RAISE EXCEPTION 'Original discount snapshot is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_original_discount BEFORE INSERT OR UPDATE ON hotel.reservations
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_original_discount();

ALTER TABLE hotel.booking_hold_requests ADD COLUMN initial_request jsonb;
UPDATE hotel.booking_hold_requests h SET initial_request=(
 SELECT jsonb_build_object('room_type_id',d.room_type_id,'quantity',d.quantity,'guest_count',r.guest_count,
   'check_in',r.check_in,'check_out',r.check_out)
 FROM hotel.reservations r JOIN hotel.reservation_details d ON d.reservation_id=r.id
 WHERE r.id=h.reservation_id ORDER BY d.id LIMIT 1
);
CREATE FUNCTION hotel.snapshot_hold_request() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='UPDATE' THEN
  IF NEW.initial_request IS DISTINCT FROM OLD.initial_request THEN
   RAISE EXCEPTION 'Initial hold request is immutable' USING ERRCODE='23514';
  END IF;
 ELSE
  SELECT jsonb_build_object('room_type_id',d.room_type_id,'quantity',d.quantity,'guest_count',r.guest_count,
    'check_in',r.check_in,'check_out',r.check_out) INTO NEW.initial_request
  FROM hotel.reservations r JOIN hotel.reservation_details d ON d.reservation_id=r.id
  WHERE r.id=NEW.reservation_id ORDER BY d.id LIMIT 1;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER snapshot_hold_request BEFORE INSERT OR UPDATE ON hotel.booking_hold_requests
 FOR EACH ROW EXECUTE FUNCTION hotel.snapshot_hold_request();

CREATE TABLE hotel.reservation_changes (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 reservation_id bigint NOT NULL REFERENCES hotel.reservations(id),
 request_id uuid NOT NULL,
 request_hash char(64) NOT NULL,
 before_data jsonb NOT NULL,
 after_data jsonb NOT NULL,
 actor_id bigint NOT NULL REFERENCES hotel.users(id),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 UNIQUE(reservation_id,request_id)
);
CREATE TABLE hotel.reservation_change_refunds (
 change_id bigint NOT NULL REFERENCES hotel.reservation_changes(id),
 refund_id bigint PRIMARY KEY REFERENCES hotel.refunds(id)
);
CREATE FUNCTION hotel.guard_change_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 RAISE EXCEPTION 'Reservation change history is immutable' USING ERRCODE='23514';
END $$;
CREATE TRIGGER guard_change_history BEFORE UPDATE OR DELETE ON hotel.reservation_changes
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_change_history();
CREATE TRIGGER guard_change_refund_history BEFORE UPDATE OR DELETE ON hotel.reservation_change_refunds
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_change_history();
CREATE FUNCTION hotel.guard_change_refund_link() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM hotel.reservation_changes c JOIN hotel.refunds f ON f.reservation_id=c.reservation_id
   WHERE c.id=NEW.change_id AND f.id=NEW.refund_id) THEN
  RAISE EXCEPTION 'Change refund must belong to the changed reservation' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_change_refund_link BEFORE INSERT ON hotel.reservation_change_refunds
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_change_refund_link();
