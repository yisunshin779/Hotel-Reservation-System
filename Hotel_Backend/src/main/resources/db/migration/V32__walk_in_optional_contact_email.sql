-- UC14 requires name, phone and identity document for a new guest, but no email or Account.
-- UC07 still requires email in application validation; existing snapshots are preserved.
ALTER TABLE hotel.reservation_guest_contacts ALTER COLUMN email DROP NOT NULL;
