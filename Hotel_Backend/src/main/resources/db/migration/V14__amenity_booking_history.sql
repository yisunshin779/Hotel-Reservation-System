-- Requests for pool/restaurant/bar/sports; separate from billable service usages during a stay.
CREATE TABLE hotel.amenity_bookings (
 id uuid PRIMARY KEY,
 code varchar(40) NOT NULL UNIQUE,
 account_id uuid NOT NULL REFERENCES hotel.account(id),
 branch_id bigint NOT NULL REFERENCES hotel.branches(id),
 amenity_id varchar(30) NOT NULL CHECK (amenity_id IN ('pool','restaurant','bar','sport')),
 booking_date date NOT NULL,
 booking_time time NOT NULL,
 guests integer NOT NULL CHECK (guests BETWEEN 1 AND 20),
 note varchar(300) NOT NULL DEFAULT '',
 status varchar(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','CONFIRMED','COMPLETED','CANCELLED')),
 created_at timestamptz NOT NULL DEFAULT now(),
 cancelled_at timestamptz
);
CREATE INDEX idx_amenity_bookings_account ON hotel.amenity_bookings(account_id,created_at DESC);
CREATE UNIQUE INDEX uq_amenity_active_slot ON hotel.amenity_bookings(account_id,branch_id,amenity_id,booking_date,booking_time)
 WHERE status IN ('PENDING','CONFIRMED');
