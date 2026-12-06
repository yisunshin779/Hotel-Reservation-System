ALTER TABLE hotel.amenity_bookings DROP CONSTRAINT amenity_bookings_status_check;
ALTER TABLE hotel.amenity_bookings ADD CONSTRAINT amenity_bookings_status_check
 CHECK (status IN ('PENDING','CONFIRMED','COMPLETED','CANCELLED','REJECTED'));
ALTER TABLE hotel.amenity_bookings ADD COLUMN decision_note varchar(300) NOT NULL DEFAULT '';
ALTER TABLE hotel.amenity_bookings ADD COLUMN reviewed_by bigint REFERENCES hotel.users(id);
ALTER TABLE hotel.amenity_bookings ADD COLUMN reviewed_at timestamptz;
ALTER TABLE hotel.amenity_bookings ADD COLUMN completed_at timestamptz;
CREATE INDEX idx_amenity_bookings_branch_status ON hotel.amenity_bookings(branch_id,status,created_at DESC);
