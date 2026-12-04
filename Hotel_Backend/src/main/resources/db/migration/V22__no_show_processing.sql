-- Report UC20: first booked night is the default fee; no payment is fabricated for unpaid bookings.
CREATE TABLE hotel.no_show_outcomes (
 reservation_id bigint PRIMARY KEY REFERENCES hotel.reservations(id),
 fee numeric(14,2) NOT NULL CHECK(fee>=0),
 retained numeric(14,2) NOT NULL CHECK(retained>=0 AND retained<=fee),
 refund_total numeric(14,2) NOT NULL CHECK(refund_total>=0),
 processed_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TRIGGER guard_no_show_outcome BEFORE UPDATE OR DELETE ON hotel.no_show_outcomes
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_change_history();
CREATE TABLE hotel.no_show_refunds (
 reservation_id bigint NOT NULL REFERENCES hotel.no_show_outcomes(reservation_id),
 refund_id bigint PRIMARY KEY REFERENCES hotel.refunds(id)
);
CREATE TRIGGER guard_no_show_refund_history BEFORE UPDATE OR DELETE ON hotel.no_show_refunds
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_change_history();
CREATE FUNCTION hotel.guard_no_show_refund_link() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM hotel.refunds WHERE id=NEW.refund_id AND reservation_id=NEW.reservation_id) THEN
  RAISE EXCEPTION 'No-show refund must belong to its reservation' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_no_show_refund_link BEFORE INSERT ON hotel.no_show_refunds
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_no_show_refund_link();

CREATE FUNCTION hotel.guard_no_show_refund_total() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE allowed numeric; allocated numeric; current_status hotel.reservation_status;
BEGIN
 SELECT status INTO current_status FROM hotel.reservations WHERE id=NEW.reservation_id FOR UPDATE;
 SELECT refund_total INTO allowed FROM hotel.no_show_outcomes WHERE reservation_id=NEW.reservation_id;
 IF current_status='NO_SHOW' AND allowed IS NOT NULL AND NEW.status IN ('PENDING','DONE') THEN
  SELECT coalesce(sum(amount),0) INTO allocated FROM hotel.refunds
   WHERE reservation_id=NEW.reservation_id AND status IN ('PENDING','DONE') AND id<>NEW.id;
  IF allocated+NEW.amount>allowed THEN RAISE EXCEPTION 'Refund exceeds no-show obligation' USING ERRCODE='23514'; END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_no_show_refund_total BEFORE INSERT OR UPDATE ON hotel.refunds
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_no_show_refund_total();
