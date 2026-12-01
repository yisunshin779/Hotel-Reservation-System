package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcArrivalDeadlineRepository implements ArrivalDeadlineRepository {
    private final JdbcTemplate jdbc;
    public JdbcArrivalDeadlineRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public Context find(long id,boolean lock){
        return jdbc.query("""
                SELECT r.id,r.branch_id,r.status,r.version,
                    coalesce(r.arrival_deadline,(r.check_in+time '23:59') AT TIME ZONE b.timezone) AS deadline,
                    (r.check_out+b.checkout_time) AT TIME ZONE b.timezone AS checkout
                FROM hotel.reservations r JOIN hotel.branches b ON b.id=r.branch_id WHERE r.id=?
                """+(lock?" FOR UPDATE OF r":""),(rs,row)->new Context(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getTimestamp("deadline").toInstant(),
                        rs.getTimestamp("checkout").toInstant(),rs.getLong("version")),id).stream().findFirst()
                .orElseThrow(()->new BookingReadException(404,"RESERVATION_NOT_FOUND","Không tìm thấy đơn."));
    }
    public Instant now(){return jdbc.queryForObject("SELECT clock_timestamp()",java.sql.Timestamp.class).toInstant();}
    public ArrivalDeadline save(Context before,Instant deadline,long actor,String reason){
        long version=jdbc.queryForObject("UPDATE hotel.reservations SET arrival_deadline=?,version=version+1,updated_at=clock_timestamp() WHERE id=? RETURNING version",
                Long.class,java.sql.Timestamp.from(deadline),before.id());
        jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
                VALUES(?,'ARRIVAL_DEADLINE_EXTENDED','reservations',?,jsonb_build_object('deadline',?::timestamptz,'version',?::bigint),
                    jsonb_build_object('deadline',?::timestamptz,'version',?::bigint,'reason',?::text),?::inet)
                """,actor,before.id(),java.sql.Timestamp.from(before.deadline()),before.version(),java.sql.Timestamp.from(deadline),version,reason,com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
        return new ArrivalDeadline(before.id(),deadline,version);
    }
}
