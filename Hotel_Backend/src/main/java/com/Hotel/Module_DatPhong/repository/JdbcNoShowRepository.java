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
                """,(rs,row)->new Candidate(rs.getLong("id"),rs.getString("code"),jdbc.query("""
                        SELECT n.room_type_id,n.quantity,n.nightly_price FROM hotel.reservation_nights n
                        JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id JOIN hotel.reservations r ON r.id=d.reservation_id
                        WHERE r.id=? AND n.stay_date=r.check_in ORDER BY n.room_type_id
                        """,(line,index)->new com.Hotel.Module_DatPhong.entity.NoShowPolicy.BookedNight(line.getLong(1),line.getInt(2),line.getBigDecimal(3)),id),
                        rs.getBigDecimal("paid"),rs.getBigDecimal("allocated")),id).stream().findFirst();
    }
    public void mark(Candidate candidate,BigDecimal fee,BigDecimal retained,BigDecimal refundTotal){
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
                VALUES('RESERVATION_NO_SHOW','reservations',?,jsonb_build_object('fee',?::numeric,'retained',?::numeric,'refundTotal',?::numeric))
                """,candidate.id(),fee,retained,refundTotal);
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
}
