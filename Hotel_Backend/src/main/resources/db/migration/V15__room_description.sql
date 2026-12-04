-- UC05/UC06/UC22: descriptive room-type metadata required by the report.
ALTER TABLE hotel.room_types ADD COLUMN view_description text;
ALTER TABLE hotel.room_types ADD COLUMN images text[] NOT NULL DEFAULT '{}';
