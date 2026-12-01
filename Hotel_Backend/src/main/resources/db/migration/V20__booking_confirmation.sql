-- UC07: stay contact snapshot is not proof of identity; stay_guests is still verified only at check-in.
CREATE TABLE hotel.reservation_guest_contacts (
 reservation_id bigint PRIMARY KEY REFERENCES hotel.reservations(id),
 full_name varchar(160) NOT NULL,email varchar(254) NOT NULL,phone varchar(25) NOT NULL
);
ALTER TABLE hotel.reservations ADD COLUMN booking_payment_mode varchar(20)
 CHECK(booking_payment_mode IN ('FULL','DEPOSIT','PAY_AT_HOTEL'));
ALTER TABLE hotel.booking_hold_requests ADD COLUMN request_kind varchar(10) NOT NULL DEFAULT 'HOLD'
 CHECK(request_kind IN ('HOLD','CONFIRM'));
ALTER TABLE hotel.booking_hold_requests ADD COLUMN confirmation_hash char(64);
ALTER TABLE hotel.booking_hold_requests ADD COLUMN confirmation_response jsonb;
ALTER TABLE hotel.booking_hold_requests ADD CONSTRAINT complete_confirmation_request
 CHECK(request_kind<>'CONFIRM' OR (confirmation_hash IS NOT NULL AND confirmation_response IS NOT NULL));
CREATE FUNCTION hotel.guard_confirmation_request() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.request_kind IS DISTINCT FROM OLD.request_kind OR NEW.confirmation_hash IS DISTINCT FROM OLD.confirmation_hash
   OR NEW.confirmation_response IS DISTINCT FROM OLD.confirmation_response THEN
  RAISE EXCEPTION 'Confirmed booking request is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_confirmation_request BEFORE UPDATE ON hotel.booking_hold_requests
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_confirmation_request();

-- An empty scope means all room types; configured scopes must cover every booked type.
CREATE TABLE hotel.promotion_room_types (
 promotion_id bigint NOT NULL REFERENCES hotel.promotions(id),room_type_id bigint NOT NULL REFERENCES hotel.room_types(id),
 PRIMARY KEY(promotion_id,room_type_id)
);
CREATE FUNCTION hotel.lock_promotion_scope() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='DELETE' THEN PERFORM 1 FROM hotel.promotions WHERE id=OLD.promotion_id FOR UPDATE;RETURN OLD; END IF;
 IF TG_OP='UPDATE' AND NEW.promotion_id<>OLD.promotion_id THEN
  RAISE EXCEPTION 'Cannot move promotion scope between promotions' USING ERRCODE='23514';
 END IF;
 PERFORM 1 FROM hotel.promotions WHERE id=NEW.promotion_id FOR UPDATE;
 RETURN NEW;
END $$;
CREATE TRIGGER lock_promotion_scope BEFORE INSERT OR UPDATE OR DELETE ON hotel.promotion_room_types
 FOR EACH ROW EXECUTE FUNCTION hotel.lock_promotion_scope();
CREATE FUNCTION hotel.guard_promotion_room_scope() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 PERFORM 1 FROM hotel.promotions WHERE id=NEW.promotion_id FOR UPDATE;
 IF EXISTS(SELECT 1 FROM hotel.promotion_room_types WHERE promotion_id=NEW.promotion_id)
   AND EXISTS(SELECT 1 FROM hotel.reservation_details d WHERE d.reservation_id=NEW.reservation_id
     AND NOT EXISTS(SELECT 1 FROM hotel.promotion_room_types p WHERE p.promotion_id=NEW.promotion_id AND p.room_type_id=d.room_type_id)) THEN
  RAISE EXCEPTION 'Promotion is not valid for every selected room type' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_promotion_room_scope BEFORE INSERT ON hotel.promotion_usages
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_promotion_room_scope();
