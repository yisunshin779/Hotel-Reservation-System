package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.ReservationCancellation;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcNoShowRepository implements NoShowRepository {
    private final JdbcTemplate jdbc;
    public JdbcNoShowRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public Optional<Outcome> outcome(long reservation){return jdbc.query("SELECT r.code,o.retained,o.refund_total FROM hotel.no_show_outcomes o JOIN hotel.reservations r ON r.id=o.reservation_id WHERE r.id=?",
            (rs,row)->new Outcome(rs.getString(1),rs.getBigDecimal(2),rs.getBigDecimal(3)),reservation).stream().findFirst();}
    public boolean ownsRefund(long reservation,long refund){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM hotel.no_show_refunds WHERE reservation_id=? AND refund_id=?)",Boolean.class,reservation,refund));}
    private static final String DUE="""
            r.status='CONFIRMED' AND r.actual_checkin IS NULL
            AND coalesce(r.arrival_deadline,(r.check_in+time '23:59') AT TIME ZONE b.timezone)<=clock_timestamp()
            AND NOT EXISTS(SELECT 1 FROM hotel.no_show_outcomes o WHERE o.reservation_id=r.id)
            """;
    public List<Long> due(){return jdbc.queryForList("SELECT r.id FROM hotel.reservations r JOIN hotel.branches b ON b.id=r.branch_id WHERE "+DUE+" ORDER BY r.id",Long.class);}
    public Optional<Candidate> lockDue(long id){
        var locked=jdbc.query("SELECT r.id FROM hotel.reservations r JOIN hotel.branches b ON b.id=r.branch_id WHERE r.id=? AND "+DUE+" FOR UPDATE OF r SKIP LOCKED",(rs,row)->rs.getLong(1),id);
        if(locked.isEmpty())return Optional.empty();
        boolean valid=Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM hotel.reservation_details WHERE reservation_id=r.id)
                    AND NOT EXISTS(SELECT 1 FROM hotel.reservation_details d WHERE d.reservation_id=r.id
                        AND NOT EXISTS(SELECT 1 FROM hotel.reservation_nights n WHERE n.reservation_detail_id=d.id
                            AND n.stay_date=r.check_in AND n.quantity=d.quantity))
                FROM hotel.reservations r WHERE r.id=?
                """,Boolean.class,id));
        if(!valid)throw new com.Hotel.Module_DatPhong.entity.BookingReadException(409,"NO_SHOW_PRICE_SNAPSHOT_MISSING","Thiếu đêm giá đã chốt; cần đối soát trước khi tính phí no-show.");
        return jdbc.query("""
                SELECT r.id,r.code,
                    coalesce((SELECT sum(amount) FROM hotel.payments WHERE reservation_id=r.id AND status='PAID'),0) AS paid,
                    coalesce((SELECT sum(amount) FROM hotel.refunds WHERE reservation_id=r.id AND status IN ('PENDING','DONE')),0) AS allocated
                FROM hotel.reservations r WHERE r.id=?
                """,(rs,row)->new Candidate(rs.getLong("id"),rs.getString("code"),lines(id),
                        rs.getBigDecimal("paid"),rs.getBigDecimal("allocated")),id).stream().findFirst();
    }
    /** Each reservation line with the no-show rule snapshotted when it was booked and its booked nights in stay order. */
    private List<com.Hotel.Module_DatPhong.entity.NoShowPolicy.BookedLine> lines(long reservation){
        var nights=new LinkedHashMap<Long,List<com.Hotel.Module_DatPhong.entity.NoShowPolicy.BookedNight>>();
        var rules=new HashMap<Long,Integer>();var types=new HashMap<Long,Long>();
        jdbc.query("""
                SELECT d.id,d.room_type_id,d.no_show_fee_nights,n.quantity,n.nightly_price
                FROM hotel.reservation_details d JOIN hotel.reservations r ON r.id=d.reservation_id
                JOIN hotel.reservation_nights n ON n.reservation_detail_id=d.id AND n.stay_date>=r.check_in
                WHERE r.id=? ORDER BY d.room_type_id,d.id,n.stay_date
                """,rs->{
                    long detail=rs.getLong(1);types.put(detail,rs.getLong(2));rules.put(detail,(Integer)rs.getObject(3));
                    nights.computeIfAbsent(detail,key->new ArrayList<>()).add(
                            new com.Hotel.Module_DatPhong.entity.NoShowPolicy.BookedNight(rs.getLong(2),rs.getInt(4),rs.getBigDecimal(5)));
                },reservation);
        return nights.entrySet().stream().map(e->new com.Hotel.Module_DatPhong.entity.NoShowPolicy.BookedLine(types.get(e.getKey()),rules.get(e.getKey()),
                List.copyOf(e.getValue()))).toList();
    }
    public void mark(Candidate candidate,BigDecimal fee,BigDecimal retained,BigDecimal refundTotal,String feeBasis){
        jdbc.update("UPDATE hotel.reservations SET status='NO_SHOW',version=version+1,updated_at=clock_timestamp() WHERE id=?",candidate.id());
        jdbc.update("INSERT INTO hotel.no_show_outcomes(reservation_id,fee,retained,refund_total) VALUES(?,?,?,?)",candidate.id(),fee,retained,refundTotal);
        jdbc.update("UPDATE hotel.promotion_usages SET reversed_at=clock_timestamp() WHERE reservation_id=? AND reversed_at IS NULL",candidate.id());
        jdbc.update("""
                WITH invalidated AS (UPDATE hotel.payment_intents i SET state='CANCELLED' FROM hotel.payments p
                    WHERE i.payment_id=p.id AND i.reservation_id=? AND i.state IN ('ACTIVE','COMPLETED')
                        AND p.status IN ('PENDING','UNPAID') RETURNING i.payment_id)
                UPDATE hotel.payments p SET status='FAILED' FROM invalidated i WHERE p.id=i.payment_id
                """,candidate.id());
        jdbc.update("""
                INSERT INTO hotel.audit_logs(action,entity_name,entity_id,after_data)
                VALUES('RESERVATION_NO_SHOW','reservations',?,jsonb_build_object('fee',?::numeric,'retained',?::numeric,'refundTotal',?::numeric,
                    'feeBasis',?::jsonb,'paid',?::numeric,'priorRefunds',?::numeric))
                """,candidate.id(),fee,retained,refundTotal,feeBasis,candidate.paid(),candidate.allocatedRefunds());
    }
    public void link(long reservation,List<ReservationCancellation.Refund> refunds){
        for(var refund:refunds){
            jdbc.update("INSERT INTO hotel.no_show_refunds(reservation_id,refund_id) VALUES(?,?)",reservation,refund.id());
            jdbc.update("""
                    INSERT INTO hotel.audit_logs(action,entity_name,entity_id,after_data)
                    VALUES('NO_SHOW_REFUND_REQUEST','refunds',?,jsonb_build_object('reservationId',?::bigint,'amount',?::numeric,'method',?::text,'status',?::text))
                    """,refund.id(),reservation,refund.amount(),refund.method(),refund.status());
        }
    }
    public RestoreCandidate lockForRestore(String code,long branchId){
        return jdbc.query("""
                SELECT r.id,r.code,r.branch_id,r.status,r.check_out,r.version,
                    (clock_timestamp() AT TIME ZONE b.timezone)::date AS today,
                    o.reservation_id IS NOT NULL AS has_outcome,o.fee,o.retained,o.refund_total
                FROM hotel.reservations r JOIN hotel.branches b ON b.id=r.branch_id
                LEFT JOIN hotel.no_show_outcomes o ON o.reservation_id=r.id
                WHERE r.code=? AND r.branch_id=? FOR UPDATE OF r
                """,(rs,row)->new RestoreCandidate(rs.getLong("id"),rs.getString("code"),rs.getLong("branch_id"),rs.getString("status"),
                    rs.getDate("today").toLocalDate(),rs.getDate("check_out").toLocalDate(),rs.getLong("version"),rs.getBoolean("has_outcome"),
                    rs.getBigDecimal("fee"),rs.getBigDecimal("retained"),rs.getBigDecimal("refund_total")),code,branchId)
            .stream().findFirst().orElseThrow(()->new com.Hotel.Module_DatPhong.entity.BookingReadException(404,"RESERVATION_NOT_FOUND","Không tìm thấy đơn đặt phòng."));
    }
    public List<Long> roomTypes(long reservation){return jdbc.queryForList("SELECT DISTINCT room_type_id FROM hotel.reservation_details WHERE reservation_id=? ORDER BY room_type_id",Long.class,reservation);}
    public void lockTypes(List<Long> types){types.stream().distinct().sorted().forEach(id->jdbc.query("SELECT pg_advisory_xact_lock(7101,?::integer)",rs->{},id));}
    public java.time.LocalDate today(long branch){return jdbc.queryForObject("SELECT (clock_timestamp() AT TIME ZONE timezone)::date FROM hotel.branches WHERE id=?",java.sql.Date.class,branch).toLocalDate();}
    public List<InventoryNight> remainingNights(long reservation,java.time.LocalDate today){return jdbc.query("""
            SELECT n.room_type_id,n.stay_date,sum(n.quantity)::integer AS quantity
            FROM hotel.reservation_nights n JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id
            WHERE d.reservation_id=? AND n.stay_date>=? GROUP BY n.room_type_id,n.stay_date ORDER BY n.room_type_id,n.stay_date
            """,(rs,row)->new InventoryNight(rs.getLong("room_type_id"),rs.getDate("stay_date").toLocalDate(),rs.getInt("quantity")),reservation,today);}
    public boolean roomTypeActive(long roomType){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT active AND deleted_at IS NULL FROM hotel.room_types WHERE id=?",Boolean.class,roomType));}
    public int available(long roomType,java.time.LocalDate date){return jdbc.queryForObject("SELECT hotel.available_count(?,?)",Integer.class,roomType,date);}
    public com.Hotel.Module_DatPhong.entity.NoShowRestoration restore(RestoreCandidate candidate,long actor,String reason){
        long version=jdbc.queryForObject("UPDATE hotel.reservations SET status='CONFIRMED',version=version+1,updated_at=clock_timestamp() WHERE id=? AND status='NO_SHOW' RETURNING version",Long.class,candidate.id());
        jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
                VALUES(?,'RESERVATION_NO_SHOW_RESTORED','reservations',?,jsonb_build_object('status','NO_SHOW','version',?::bigint),
                    jsonb_build_object('status','CONFIRMED','version',?::bigint,'reason',?::text,'noShowFee',?::numeric,
                        'retained',?::numeric,'refundTotal',?::numeric),?::inet)
                """,actor,candidate.id(),candidate.version(),version,reason,candidate.fee(),candidate.retained(),candidate.refundTotal(),
                com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
        return new com.Hotel.Module_DatPhong.entity.NoShowRestoration(candidate.code(),"CONFIRMED",version);
    }
}
