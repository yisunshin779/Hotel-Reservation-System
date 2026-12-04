ALTER TABLE hotel.promotions ADD COLUMN version integer NOT NULL DEFAULT 0 CHECK(version>=0);
