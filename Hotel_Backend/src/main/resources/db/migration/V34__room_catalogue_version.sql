-- UC22 metadata edits use the same optimistic revision convention as other administrative catalogues.
ALTER TABLE hotel.room_types ADD COLUMN version integer NOT NULL DEFAULT 0;
ALTER TABLE hotel.room_types ADD CONSTRAINT ck_room_type_version CHECK(version>=0);
