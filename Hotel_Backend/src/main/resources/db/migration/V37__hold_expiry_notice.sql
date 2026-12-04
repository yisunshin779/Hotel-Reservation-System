-- OC-07.03 / UC08 alternative 5a: when the expiry job really cancels an unpaid hold, the customer is told.
-- Same body as V8 plus one outbox row. The row is written in the transaction that cancels the
-- reservation, releases its inventory, reverses its promotion use and (V12) releases open payment
-- selections, so a rollback removes all of them together.
-- Only rows locked here while still PENDING_PAYMENT and past hold_expires_at are cancelled. A row that a
-- payment confirmation holds is skipped, and one that the payment already confirmed no longer matches,
-- so a paid reservation never receives this notice. event_key is unique: repeated or concurrent runs
-- queue at most one notice per reservation.
CREATE OR REPLACE FUNCTION hotel.expire_holds() RETURNS integer LANGUAGE plpgsql AS $$
DECLARE r record; counter integer:=0;
BEGIN
 FOR r IN SELECT id,code FROM hotel.reservations
          WHERE status='PENDING_PAYMENT' AND hold_expires_at<=now()
          ORDER BY id FOR UPDATE SKIP LOCKED
 LOOP
  PERFORM hotel.cancel_reservation(r.id,'HOLD_TIMEOUT');
  INSERT INTO hotel.reservation_notice_requests(reservation_id,event_key,subject,message)
  VALUES(r.id,'HOLD_EXPIRED:'||r.id,
         'Đơn đặt phòng '||r.code||' đã hết thời gian giữ phòng',
         'Đơn '||r.code||' chưa được xác nhận thanh toán trong thời gian giữ phòng nên đã được hủy và phòng đã được nhả.'
         ||E'\nLựa chọn thanh toán chưa hoàn tất đã bị hủy; hệ thống không ghi nhận khoản thu nào cho lựa chọn này.'
         ||E'\nNếu mã khuyến mãi đã được áp dụng, lượt dùng mã đã được hoàn lại. Bạn có thể đặt lại nếu vẫn còn phòng.')
  ON CONFLICT (event_key) DO NOTHING;
  counter:=counter+1;
 END LOOP;
 RETURN counter;
END $$;
