ALTER TABLE hotel.services ADD COLUMN version integer NOT NULL DEFAULT 0 CHECK(version>=0);
CREATE UNIQUE INDEX uq_services_normalized_name ON hotel.services(branch_id,lower(btrim(category)),lower(btrim(name)));
