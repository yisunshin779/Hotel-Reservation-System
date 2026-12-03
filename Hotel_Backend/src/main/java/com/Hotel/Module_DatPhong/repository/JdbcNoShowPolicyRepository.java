package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.BookingReadException;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcNoShowPolicyRepository implements NoShowPolicyRepository {
    private final JdbcTemplate jdbc;
    public JdbcNoShowPolicyRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void lockRoomType(long id){
        jdbc.query("SELECT pg_advisory_xact_lock(7101,?::integer)",rs->{},id);
        if(jdbc.query("SELECT id FROM hotel.room_types WHERE id=? AND deleted_at IS NULL FOR UPDATE",(rs,row)->rs.getLong(1),id).isEmpty())
            throw new BookingReadException(404,"ROOM_TYPE_NOT_FOUND","Không tìm thấy loại phòng.");
    }
    public Optional<Integer> feeNights(long type){
        return jdbc.queryForList("SELECT fee_nights FROM hotel.room_no_show_policies WHERE room_type_id=?",Integer.class,type).stream().findFirst();
    }
    private void audit(long type,long actor,String action,Integer before,Integer after){
        jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
                VALUES(?,?,'room_types',?,
                    CASE WHEN ?::integer IS NULL THEN jsonb_build_object('noShowFeeNights',NULL,'defaultFirstNight',true)
                         ELSE jsonb_build_object('noShowFeeNights',?::integer,'defaultFirstNight',false) END,
                    CASE WHEN ?::integer IS NULL THEN jsonb_build_object('noShowFeeNights',NULL,'defaultFirstNight',true)
                         ELSE jsonb_build_object('noShowFeeNights',?::integer,'defaultFirstNight',false) END,?::inet)
                """,actor,action,type,before,before,after,after,com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
    }
    public void save(long type,int feeNights,long actor){
        Integer before=feeNights(type).orElse(null);
        if(before!=null && before==feeNights)return;
        jdbc.update("""
                INSERT INTO hotel.room_no_show_policies(room_type_id,fee_nights,updated_by) VALUES(?,?,?)
                ON CONFLICT(room_type_id) DO UPDATE SET fee_nights=excluded.fee_nights,updated_by=excluded.updated_by,updated_at=clock_timestamp()
                """,type,feeNights,actor);
        audit(type,actor,"NO_SHOW_POLICY_CHANGED",before,feeNights);
    }
    public boolean remove(long type,long actor){
        Integer before=feeNights(type).orElse(null);
        if(before==null)return false;
        jdbc.update("DELETE FROM hotel.room_no_show_policies WHERE room_type_id=?",type);
        audit(type,actor,"NO_SHOW_POLICY_REMOVED",before,null);
        return true;
    }
}
