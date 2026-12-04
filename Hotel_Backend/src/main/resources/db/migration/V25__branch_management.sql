ALTER TABLE hotel.branches ADD COLUMN version integer NOT NULL DEFAULT 0 CHECK(version>=0);
-- A name differs neither by surrounding whitespace nor case for the report's uniqueness rule.
CREATE UNIQUE INDEX uq_branches_name_normalized ON hotel.branches(lower(btrim(name)));
