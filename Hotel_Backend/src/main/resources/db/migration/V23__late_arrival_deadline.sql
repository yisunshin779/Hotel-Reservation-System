-- UC20.01: null means the report's default 23:59 on the check-in date in branch local time.
ALTER TABLE hotel.reservations ADD COLUMN arrival_deadline timestamptz;
