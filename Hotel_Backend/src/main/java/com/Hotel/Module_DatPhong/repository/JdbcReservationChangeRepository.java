package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcReservationChangeRepository implements ReservationChangeRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public JdbcReservationChangeRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    private String json(Object value){try{return json.writeValueAsString(value);}catch(JsonProcessingException ex){throw new UncheckedIOException(ex);}}
    public Context owned(long customer,String code,boolean lock) {
        if(lock && jdbc.query("SELECT id FROM hotel.reservations WHERE customer_id=? AND code=? FOR UPDATE",
                (rs,row)->rs.getLong(1),customer,code).isEmpty())throw missing();
        return readContext(customer,code);
    }
    public Context scoped(Long branch,String code,boolean lock) {
        var params=new ArrayList<Object>();params.add(code);
        String scope="";
        if(branch!=null){scope=" AND branch_id=?";params.add(branch);}
        long customer=jdbc.query("SELECT customer_id FROM hotel.reservations WHERE code=?"+scope+(lock?" FOR UPDATE":""),
                (rs,row)->rs.getLong(1),params.toArray()).stream().findFirst().orElseThrow(this::missing);
        return readContext(customer,code);
    }
    private Context readContext(long customer,String code) {
        return jdbc.query("""
                SELECT r.*, (clock_timestamp() AT TIME ZONE b.timezone)::date AS today,
                    coalesce((SELECT sum(amount) FROM hotel.payments WHERE reservation_id=r.id AND status='PAID'),0) AS paid,
                    coalesce((SELECT sum(amount) FROM hotel.refunds WHERE reservation_id=r.id AND status IN ('PENDING','DONE')),0) AS allocated
                FROM hotel.reservations r JOIN hotel.branches b ON b.id=r.branch_id
                WHERE r.customer_id=? AND r.code=?
                """,(rs,row)->new Context(rs.getLong("id"),rs.getString("code"),rs.getLong("version"),rs.getLong("branch_id"),
                        rs.getString("status"),rs.getTimestamp("hold_expires_at")==null?null:rs.getTimestamp("hold_expires_at").toInstant(),
                        rs.getDate("today").toLocalDate(),rs.getBigDecimal("original_discount_amount"),rs.getBigDecimal("quoted_total"),
                        rs.getBigDecimal("paid"),rs.getBigDecimal("allocated")),customer,code).stream().findFirst().orElseThrow(this::missing);
    }
    private BookingReadException missing(){return new BookingReadException(404,"RESERVATION_NOT_FOUND","Không tìm thấy đơn đặt phòng của bạn.");}
    public Optional<Replay> replay(long reservation,UUID request) {
        return jdbc.query("SELECT request_hash,after_data::text FROM hotel.reservation_changes WHERE reservation_id=? AND request_id=?",
                (rs,row)->{try{return new Replay(rs.getString(1),json.readValue(rs.getString(2),ReservationChange.Result.class));}
                    catch(JsonProcessingException ex){throw new UncheckedIOException(ex);}},reservation,request).stream().findFirst().map(replay->{
            var base=replay.result();
            var refunds=jdbc.query("""
                    SELECT f.id,f.payment_id,p.method,f.amount,f.status FROM hotel.reservation_change_refunds l
                    JOIN hotel.refunds f ON f.id=l.refund_id JOIN hotel.payments p ON p.id=f.payment_id
                    WHERE l.change_id=? ORDER BY f.id
                    """,(rs,row)->new ReservationCancellation.Refund(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getBigDecimal(4),rs.getString(5)),base.changeId());
            return new Replay(replay.requestHash(),new ReservationChange.Result(base.changeId(),base.code(),base.version(),base.status(),base.holdExpiresAt(),base.quote(),refunds));
        });
    }
    public void lockTypes(long reservation,List<ReservationChange.Item> items) {
        var types=new TreeSet<Long>(jdbc.queryForList("SELECT room_type_id FROM hotel.reservation_details WHERE reservation_id=?",Long.class,reservation));
        items.forEach(item->types.add(item.roomTypeId()));
        for(long type:types)jdbc.query("SELECT pg_advisory_xact_lock(7101,?::integer)",rs->{},type);
    }
    public List<ReservationChange.Room> quoteRooms(Context context,ReservationChange.Target target) {
        var rooms=new ArrayList<ReservationChange.Room>();long capacity=0;
        for(var item:target.items()) {
            var metadata=jdbc.query("""
                    SELECT t.capacity,
                        CASE WHEN d.id IS NOT NULL THEN d.free_cancel_hours ELSE p.free_before_hours END AS hours,
                        CASE WHEN d.id IS NOT NULL THEN d.cancellation_fee_percent ELSE p.late_fee_percent END AS percent
                    FROM hotel.room_types t JOIN hotel.branches b ON b.id=t.branch_id AND b.active AND b.deleted_at IS NULL
                    LEFT JOIN hotel.reservation_details d ON d.room_type_id=t.id AND d.reservation_id=?
                    LEFT JOIN hotel.room_cancellation_policies p ON p.room_type_id=t.id
                    WHERE t.id=? AND t.branch_id=? AND t.active AND t.deleted_at IS NULL
                    """,(rs,row)->new Object[]{rs.getInt("capacity"),rs.getObject("hours")==null?null:
                            new CancellationPolicy(rs.getInt("hours"),rs.getBigDecimal("percent"))},context.id(),item.roomTypeId(),context.branchId())
                    .stream().findFirst().orElseThrow(()->new BookingReadException(409,"ROOM_TYPE_UNAVAILABLE","Loại phòng mới phải đang hoạt động và cùng chi nhánh."));
            capacity+=(long)(Integer)metadata[0]*item.quantity();
            var nights=jdbc.query("""
                    SELECT day::date AS stay_date,hotel.nightly_rate(?,day::date) AS price,
                        hotel.available_count(?,day::date)+coalesce((
                            SELECT sum(n.quantity) FROM hotel.reservation_nights n
                            JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id
                            JOIN hotel.reservations r ON r.id=d.reservation_id
                            WHERE r.id=? AND n.room_type_id=? AND n.stay_date=day::date
                                AND (r.status IN ('CONFIRMED','CHECKED_IN') OR (r.status='PENDING_PAYMENT' AND r.hold_expires_at>now()))
                        ),0) AS available
                    FROM generate_series(?::date::timestamp,(?::date-1)::timestamp,interval '1 day') day ORDER BY day
                    """,(rs,row)->{
                        if(rs.getLong("available")<item.quantity())throw new BookingReadException(409,"INSUFFICIENT_INVENTORY","Không còn đủ phòng cho kỳ ở mới; đơn cũ được giữ nguyên.");
                        return new ReservationChange.Night(rs.getDate("stay_date").toLocalDate(),rs.getBigDecimal("price"));
                    },item.roomTypeId(),item.roomTypeId(),context.id(),item.roomTypeId(),target.checkIn(),target.checkOut());
            var subtotal=nights.stream().map(ReservationChange.Night::price).reduce(BigDecimal.ZERO,BigDecimal::add)
                    .multiply(BigDecimal.valueOf(item.quantity()));
            rooms.add(new ReservationChange.Room(item.roomTypeId(),item.quantity(),subtotal,nights,(CancellationPolicy)metadata[1]));
        }
        if(capacity<target.guestCount())throw new IllegalArgumentException("Số người vượt sức chứa của các phòng mới.");
        return rooms;
    }
    public ReservationChange.Result apply(Context context,ReservationChange.Quote quote,UUID request,String hash,long actor,
            String status,String auditAction,String ip) {
        if(jdbc.queryForObject("SELECT count(*) FROM hotel.room_assignments a JOIN hotel.reservation_details d ON d.id=a.reservation_detail_id WHERE d.reservation_id=?",Long.class,context.id())>0)
            throw new BookingReadException(409,"ROOM_ALREADY_ASSIGNED","Đơn đã có lịch sử gán phòng; cần xử lý tại quầy.");
        String before=jdbc.queryForObject("""
                SELECT jsonb_build_object('reservation',to_jsonb(r),
                    'details',(SELECT jsonb_agg(to_jsonb(d) ORDER BY d.id) FROM hotel.reservation_details d WHERE d.reservation_id=r.id),
                    'nights',(SELECT jsonb_agg(to_jsonb(n) ORDER BY n.reservation_detail_id,n.stay_date) FROM hotel.reservation_nights n
                        JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id WHERE d.reservation_id=r.id))::text
                FROM hotel.reservations r WHERE r.id=?
                """,String.class,context.id());
        // Unsettled QR and pay-at-hotel cash selections refer to the old quote, and can no longer be collected.
        jdbc.update("""
                WITH invalidated AS (UPDATE hotel.payment_intents i SET state='CANCELLED' FROM hotel.payments p
                    WHERE i.payment_id=p.id AND i.reservation_id=? AND i.state IN ('ACTIVE','COMPLETED')
                        AND p.status IN ('PENDING','UNPAID') RETURNING i.payment_id)
                UPDATE hotel.payments p SET status='FAILED' FROM invalidated i WHERE p.id=i.payment_id
                """,context.id());
        // UC20 rule booked per room type (D-2026-12-03-01): kept for a type that stays on the reservation, even when NULL.
        var bookedNoShowRules=new HashMap<Long,Integer>();
        jdbc.query("SELECT room_type_id,no_show_fee_nights FROM hotel.reservation_details WHERE reservation_id=?",
                rs->{bookedNoShowRules.put(rs.getLong(1),(Integer)rs.getObject(2));},context.id());
        jdbc.update("DELETE FROM hotel.reservation_nights n USING hotel.reservation_details d WHERE n.reservation_detail_id=d.id AND d.reservation_id=?",context.id());
        jdbc.update("DELETE FROM hotel.reservation_details WHERE reservation_id=?",context.id());
        for(var room:quote.rooms()) {
            long detail=jdbc.queryForObject("""
                    INSERT INTO hotel.reservation_details(reservation_id,room_type_id,quantity,nightly_average,subtotal)
                    VALUES(?,?,?,?,?) RETURNING id
                    """,Long.class,context.id(),room.roomTypeId(),room.quantity(),room.subtotal().divide(
                            BigDecimal.valueOf((long)room.quantity()*room.nights().size()),2,RoundingMode.HALF_UP),room.subtotal());
            // Same-type changes retain the booked policy (including an absent historical policy).
            jdbc.update("UPDATE hotel.reservation_details SET free_cancel_hours=?,cancellation_fee_percent=? WHERE id=?",
                    room.cancellationPolicy()==null?null:room.cancellationPolicy().freeBeforeHours(),
                    room.cancellationPolicy()==null?null:room.cancellationPolicy().lateFeePercent(),detail);
            if(bookedNoShowRules.containsKey(room.roomTypeId()))
                jdbc.update("UPDATE hotel.reservation_details SET no_show_fee_nights=? WHERE id=?",bookedNoShowRules.get(room.roomTypeId()),detail);
            for(var night:room.nights())jdbc.update("INSERT INTO hotel.reservation_nights(reservation_detail_id,room_type_id,stay_date,quantity,nightly_price) VALUES(?,?,?,?,?)",
                    detail,room.roomTypeId(),night.date(),room.quantity(),night.price());
        }
        var target=quote.target();
        var changed=jdbc.queryForObject("""
                UPDATE hotel.reservations SET check_in=?,check_out=?,guest_count=?,room_subtotal=?,discount_amount=?,quoted_total=?,
                    status=?::hotel.reservation_status,
                    hold_expires_at=CASE WHEN ?='PENDING_PAYMENT' THEN clock_timestamp()+interval '15 minutes'
                        WHEN status='PENDING_PAYMENT' THEN NULL ELSE hold_expires_at END,
                    version=version+1,updated_at=clock_timestamp() WHERE id=? RETURNING version,hold_expires_at
                """,(rs,row)->new Object[]{rs.getLong(1),rs.getTimestamp(2)==null?null:rs.getTimestamp(2).toInstant()},
                target.checkIn(),target.checkOut(),target.guestCount(),quote.subtotal(),quote.discount(),quote.total(),status,status,context.id());
        long change=jdbc.queryForObject("SELECT nextval(pg_get_serial_sequence('hotel.reservation_changes','id'))",Long.class);
        var result=new ReservationChange.Result(change,context.code(),(Long)changed[0],status,(java.time.Instant)changed[1],quote,List.of());
        jdbc.update("""
                INSERT INTO hotel.reservation_changes(id,reservation_id,request_id,request_hash,before_data,after_data,actor_id)
                OVERRIDING SYSTEM VALUE VALUES(?,?,?,?,?::jsonb,?::jsonb,?)
                """,change,context.id(),request,hash,before,json(result),actor);
        jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
                VALUES(?,?, 'reservations', ?,?::jsonb,?::jsonb,?::inet)
                """,actor,auditAction,context.id(),before,json(result),ip);
        return result;
    }
    public void linkRefunds(long change,List<ReservationCancellation.Refund> refunds) {
        for(var refund:refunds)jdbc.update("INSERT INTO hotel.reservation_change_refunds(change_id,refund_id) VALUES(?,?)",change,refund.id());
    }
    public Optional<String> changeRefundCode(long reservation,long refund) {
        return jdbc.query("""
                SELECT r.code FROM hotel.reservation_changes c JOIN hotel.reservation_change_refunds l ON l.change_id=c.id
                JOIN hotel.reservations r ON r.id=c.reservation_id WHERE r.id=? AND l.refund_id=?
                """,(rs,row)->rs.getString(1),reservation,refund).stream().findFirst();
    }
}
