package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcCancellationPolicyRepository implements CancellationPolicyRepository {
    private final JdbcTemplate jdbc;
    public JdbcCancellationPolicyRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void lockRoomType(long id){
        // make_reservation serializes inventory through this advisory lock, not a room_types row lock.
        jdbc.query("SELECT pg_advisory_xact_lock(7101,?::integer)",rs->{},id);
        if(jdbc.query("SELECT id FROM hotel.room_types WHERE id=? AND deleted_at IS NULL FOR UPDATE",(rs,row)->rs.getLong(1),id).isEmpty())
            throw new BookingReadException(404,"ROOM_TYPE_NOT_FOUND","Không tìm thấy loại phòng.");
    }
    public Optional<CancellationPolicy> policy(long type){
        return jdbc.query("SELECT free_before_hours,late_fee_percent FROM hotel.room_cancellation_policies WHERE room_type_id=?",
                (rs,row)->new CancellationPolicy(rs.getInt(1),rs.getBigDecimal(2)),type).stream().findFirst();
    }
    public void save(long type,CancellationPolicy policy,long actor){
        var before=policy(type).orElse(null);
        jdbc.update("""
                INSERT INTO hotel.room_cancellation_policies(room_type_id,free_before_hours,late_fee_percent,updated_by)
                VALUES(?,?,?,?) ON CONFLICT(room_type_id) DO UPDATE SET free_before_hours=excluded.free_before_hours,
                    late_fee_percent=excluded.late_fee_percent,updated_by=excluded.updated_by,updated_at=clock_timestamp()
                """,type,policy.freeBeforeHours(),policy.lateFeePercent(),actor);
        jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
                VALUES(?,'CANCELLATION_POLICY_CHANGED','room_types',?,
                    CASE WHEN ?::integer IS NULL THEN NULL ELSE jsonb_build_object('freeBeforeHours',?::integer,'lateFeePercent',?::numeric) END,
                    jsonb_build_object('freeBeforeHours',?::integer,'lateFeePercent',?::numeric),?::inet)
                """,actor,type,before==null?null:before.freeBeforeHours(),before==null?null:before.freeBeforeHours(),
                before==null?null:before.lateFeePercent(),policy.freeBeforeHours(),policy.lateFeePercent(),com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
    }
}
