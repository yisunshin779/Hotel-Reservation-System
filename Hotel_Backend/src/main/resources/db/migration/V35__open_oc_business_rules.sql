-- Business rules selected by the implementation team under the user's delegation on 2026-12-02.
-- New fields are additive; booking and invoice snapshots remain unchanged.
ALTER TABLE hotel.services ADD COLUMN service_group varchar(30);
UPDATE hotel.services
SET service_group = CASE
  WHEN upper(btrim(category)) IN ('FOOD_AND_BEVERAGE','FOOD') OR lower(btrim(category)) IN ('ăn uống','an uong') THEN 'FOOD_AND_BEVERAGE'
  WHEN upper(btrim(category))='LAUNDRY' OR lower(btrim(category)) IN ('giặt ủi','giat ui') THEN 'LAUNDRY'
  WHEN upper(btrim(category)) IN ('MINIBAR','MINI BAR') THEN 'MINIBAR'
  WHEN upper(btrim(category)) IN ('TRANSPORTATION','TRANSPORT') OR lower(btrim(category)) IN ('đưa đón','dua don') THEN 'TRANSPORTATION'
  WHEN upper(btrim(category))='OTHER' OR lower(btrim(category)) IN ('khác','khac') THEN 'OTHER'
  ELSE 'OTHER'
END;
ALTER TABLE hotel.services ALTER COLUMN service_group SET NOT NULL;
ALTER TABLE hotel.services ADD CONSTRAINT services_service_group_valid
  CHECK(service_group IN ('FOOD_AND_BEVERAGE','LAUNDRY','MINIBAR','TRANSPORTATION','OTHER'));

ALTER TABLE hotel.promotions ADD COLUMN customer_scope varchar(30) NOT NULL DEFAULT 'ALL_CUSTOMERS';
ALTER TABLE hotel.promotions ADD CONSTRAINT promotions_customer_scope_valid
  CHECK(customer_scope IN ('ALL_CUSTOMERS','FIRST_TIME_CUSTOMERS','RETURNING_CUSTOMERS','FREQUENT_CUSTOMERS','VIP'));
CREATE INDEX idx_reservations_customer_checked_out ON hotel.reservations(customer_id,created_at)
  WHERE status='CHECKED_OUT';

ALTER TABLE hotel.stay_guests ADD COLUMN verification_valid boolean NOT NULL DEFAULT true;

-- Serialize canonical reservation creation against branch deactivation.
CREATE FUNCTION hotel.guard_active_reservation_branch() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE branch_active boolean;
BEGIN
 IF NEW.status IN ('PENDING_PAYMENT','CONFIRMED','CHECKED_IN') THEN
   SELECT active AND deleted_at IS NULL INTO branch_active FROM hotel.branches WHERE id=NEW.branch_id FOR SHARE;
   IF NOT coalesce(branch_active,false) THEN
     RAISE EXCEPTION 'Reservation branch is inactive' USING ERRCODE='23514';
   END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER guard_active_reservation_branch BEFORE INSERT OR UPDATE OF branch_id,status ON hotel.reservations
 FOR EACH ROW EXECUTE FUNCTION hotel.guard_active_reservation_branch();
