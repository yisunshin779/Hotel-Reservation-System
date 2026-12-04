-- UC10/11: immutable cancellation outcome and transactional notices. No default cancellation fee.
CREATE TABLE hotel.reservation_cancellations (
 reservation_id bigint PRIMARY KEY REFERENCES hotel.reservations(id),
 request_id uuid NOT NULL,
 reason varchar(500) NOT NULL CHECK(length(btrim(reason))>0),
 fee numeric(14,2) NOT NULL CHECK(fee>=0),
 retained numeric(14,2) NOT NULL CHECK(retained>=0 AND retained<=fee),
 refund_total numeric(14,2) NOT NULL CHECK(refund_total>=0),
 actor_id bigint NOT NULL REFERENCES hotel.users(id),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TABLE hotel.reservation_notice_requests (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 reservation_id bigint NOT NULL REFERENCES hotel.reservations(id),
 event_key varchar(100) NOT NULL UNIQUE,
 subject text NOT NULL,
 message text NOT NULL,
 status varchar(20) NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','SENT','FAILED')),
 attempts integer NOT NULL DEFAULT 0 CHECK(attempts>=0),
 next_attempt_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 locked_until timestamptz,
 last_error varchar(60),
 sent_at timestamptz,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX idx_reservation_notice_due ON hotel.reservation_notice_requests(next_attempt_at) WHERE status='PENDING';

CREATE FUNCTION hotel.guard_cancellation_outcome() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP<>'INSERT' THEN
  RAISE EXCEPTION 'Cancellation outcome is immutable' USING ERRCODE='23514';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM hotel.reservations WHERE id=NEW.reservation_id AND status='CANCELLED') THEN
  RAISE EXCEPTION 'Cancellation outcome requires a cancelled reservation' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_cancellation_outcome BEFORE INSERT OR UPDATE OR DELETE ON hotel.reservation_cancellations
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_cancellation_outcome();

-- Same parent lock as every financial writer; PENDING refunds reserve capacity alongside DONE.
CREATE FUNCTION hotel.guard_cancellation_refund() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE allowed numeric; allocated numeric;
BEGIN
 PERFORM 1 FROM hotel.reservations WHERE id=NEW.reservation_id FOR UPDATE;
 SELECT refund_total INTO allowed FROM hotel.reservation_cancellations WHERE reservation_id=NEW.reservation_id;
 IF allowed IS NOT NULL AND NEW.status IN ('PENDING','DONE') THEN
  SELECT coalesce(sum(amount),0) INTO allocated FROM hotel.refunds
   WHERE reservation_id=NEW.reservation_id AND status IN ('PENDING','DONE') AND id<>NEW.id;
  IF allocated+NEW.amount>allowed THEN
   RAISE EXCEPTION 'Refund exceeds cancellation obligation' USING ERRCODE='23514';
  END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_cancellation_refund BEFORE INSERT OR UPDATE ON hotel.refunds
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_cancellation_refund();
