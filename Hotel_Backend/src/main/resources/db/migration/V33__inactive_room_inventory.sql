-- UC22: an inactive room must not also be deducted as an active maintenance room.
CREATE OR REPLACE FUNCTION hotel.available_count(p_room_type bigint,p_day date) RETURNS integer
LANGUAGE sql STABLE AS $$
 SELECT (SELECT count(*)::integer FROM hotel.rooms WHERE room_type_id=p_room_type AND active AND deleted_at IS NULL)
 - (SELECT count(*)::integer FROM hotel.room_maintenance m JOIN hotel.rooms r ON r.id=m.room_id
    WHERE r.room_type_id=p_room_type AND r.active AND r.deleted_at IS NULL AND m.active AND m.starts_on<=p_day AND m.ends_on>p_day)
 - coalesce((SELECT sum(n.quantity)::integer FROM hotel.reservation_nights n
    JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id JOIN hotel.reservations b ON b.id=d.reservation_id
    WHERE n.room_type_id=p_room_type AND n.stay_date=p_day AND
      (b.status IN ('CONFIRMED','CHECKED_IN') OR (b.status='PENDING_PAYMENT' AND b.hold_expires_at>now()))),0)
 - coalesce((SELECT sum(m.quantity_delta)::integer FROM hotel.stay_inventory_movements m
    JOIN hotel.reservations b ON b.id=m.reservation_id WHERE m.room_type_id=p_room_type AND m.stay_date=p_day
      AND b.status IN ('CONFIRMED','CHECKED_IN')),0);
$$;
