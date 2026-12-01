package com.Hotel.Module_BaoTri.repository;

import com.Hotel.Module_BaoTri.entity.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcMaintenanceRepository implements MaintenanceRepository {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    public JdbcMaintenanceRepository(JdbcTemplate jdbc){this.jdbc=jdbc;this.named=new NamedParameterJdbcTemplate(jdbc);}
    private static final String ROOM="""
        SELECT r.*,r.active AND r.deleted_at IS NULL AS usable,b.active AND b.deleted_at IS NULL AS branch_active,
          (clock_timestamp() AT TIME ZONE b.timezone)::date AS today
        FROM hotel.rooms r JOIN hotel.branches b ON b.id=r.branch_id WHERE r.id=?
        """;
    public MaintenanceRoom room(long id,boolean lock){
        if(lock)jdbc.query("SELECT id FROM hotel.rooms WHERE id=? FOR UPDATE",rs->{},id);
        return jdbc.query(ROOM,(rs,row)->new MaintenanceRoom(rs.getLong("id"),rs.getLong("branch_id"),rs.getLong("room_type_id"),
            rs.getString("room_number"),rs.getBoolean("usable"),rs.getBoolean("branch_active"),rs.getString("occupancy"),rs.getString("cleaning"),rs.getInt("version"),rs.getDate("today").toLocalDate()),id)
            .stream().findFirst().orElseThrow(()->new MaintenanceException(404,"ROOM_NOT_FOUND","Không tìm thấy phòng.",Map.of()));
    }
    private static Instant instant(ResultSet rs,String field)throws SQLException{var time=rs.getTimestamp(field);return time==null?null:time.toInstant();}
    private static Long number(ResultSet rs,String field)throws SQLException{var value=rs.getObject(field);return value==null?null:((Number)value).longValue();}
    private MaintenancePeriod map(ResultSet rs,int row)throws SQLException{
        return new MaintenancePeriod(rs.getLong("id"),rs.getLong("room_id"),rs.getDate("starts_on").toLocalDate(),rs.getDate("ends_on").toLocalDate().minusDays(1),
            rs.getString("reason"),rs.getBoolean("active"),number(rs,"created_by"),instant(rs,"created_at"),instant(rs,"started_at"),instant(rs,"closed_at"),number(rs,"closed_by"),rs.getString("close_kind"),rs.getLong("version"));
    }
    public List<MaintenancePeriod> history(long room){return jdbc.query("SELECT * FROM hotel.room_maintenance WHERE room_id=? ORDER BY starts_on DESC,id DESC",this::map,room);}
    public MaintenancePeriod period(long id,boolean lock){return jdbc.query("SELECT * FROM hotel.room_maintenance WHERE id=?"+(lock?" FOR UPDATE":""),this::map,id).stream().findFirst()
        .orElseThrow(()->new MaintenanceException(404,"MAINTENANCE_NOT_FOUND","Không tìm thấy lịch bảo trì.",Map.of()));}
    public void lockDemand(long type,MaintenancePlan plan){
        // Parent reservations precede the inventory lock, as in Payment/Stay/Change. Include expired pending
        // rows so a payment already holding the parent lock cannot confirm behind the capacity check.
        jdbc.query("""
            SELECT r.id FROM hotel.reservations r WHERE r.status IN ('PENDING_PAYMENT','CONFIRMED','CHECKED_IN') AND (
              EXISTS(SELECT 1 FROM hotel.reservation_details d JOIN hotel.reservation_nights n ON n.reservation_detail_id=d.id
                WHERE d.reservation_id=r.id AND n.room_type_id=? AND n.stay_date>=? AND n.stay_date<?)
              OR EXISTS(SELECT 1 FROM hotel.stay_inventory_movements m WHERE m.reservation_id=r.id AND m.room_type_id=? AND m.stay_date>=? AND m.stay_date<?))
            ORDER BY r.id FOR UPDATE OF r
            """,rs->{},type,plan.startsOn(),plan.endExclusive(),type,plan.startsOn(),plan.endExclusive());
    }
    public void lockType(long type){jdbc.query("SELECT pg_advisory_xact_lock(7101,?::integer)",rs->{},type);}
    private MaintenanceBooking booking(ResultSet rs,int row)throws SQLException{return new MaintenanceBooking(rs.getLong("id"),rs.getString("code"),rs.getString("status"),rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate());}
    public List<MaintenanceBooking> occupants(long room,MaintenancePlan plan){
        return jdbc.query("""
            SELECT DISTINCT r.id,r.code,r.status,r.check_in,r.check_out FROM hotel.room_assignments a
            JOIN hotel.reservation_details d ON d.id=a.reservation_detail_id JOIN hotel.reservations r ON r.id=d.reservation_id
            JOIN hotel.branches b ON b.id=r.branch_id
            WHERE a.room_id=? AND a.released_at IS NULL AND r.status='CHECKED_IN'
              AND (coalesce(a.arrival_at,a.assigned_at) AT TIME ZONE b.timezone)::date<?
              AND (r.check_out>? OR (r.check_out+b.checkout_time)<(clock_timestamp() AT TIME ZONE b.timezone))
            ORDER BY r.id
            """,this::booking,room,plan.endExclusive(),plan.startsOn());
    }
    public List<MaintenancePlan.Capacity> inventory(long type,MaintenancePlan plan){
        return jdbc.query("SELECT day::date,hotel.available_count(?,day::date) AS remaining FROM generate_series(?::date,(?::date)-1,interval '1 day') day ORDER BY day",
            (rs,row)->new MaintenancePlan.Capacity(rs.getDate(1).toLocalDate(),rs.getInt(2)),type,plan.startsOn(),plan.endExclusive());
    }
    public List<MaintenanceBooking> affected(long type,List<LocalDate> dates){
        return named.query("""
            WITH quantities AS (
              SELECT d.reservation_id,n.stay_date,n.quantity::bigint AS quantity FROM hotel.reservation_nights n
              JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id WHERE n.room_type_id=:type AND n.stay_date IN (:dates)
              UNION ALL
              SELECT m.reservation_id,m.stay_date,m.quantity_delta::bigint FROM hotel.stay_inventory_movements m
              JOIN hotel.reservations r ON r.id=m.reservation_id WHERE m.room_type_id=:type AND m.stay_date IN (:dates) AND r.status IN ('CONFIRMED','CHECKED_IN')
            ), demand AS (SELECT reservation_id,stay_date FROM quantities GROUP BY reservation_id,stay_date HAVING sum(quantity)>0)
            SELECT r.id,r.code,r.status,r.check_in,r.check_out FROM hotel.reservations r
            WHERE (r.status IN ('CONFIRMED','CHECKED_IN') OR (r.status='PENDING_PAYMENT' AND r.hold_expires_at>now()))
              AND EXISTS(SELECT 1 FROM demand d WHERE d.reservation_id=r.id) ORDER BY r.id
            """,Map.of("type",type,"dates",dates),this::booking);
    }
    private String snapshot(long id){return jdbc.queryForObject("SELECT jsonb_build_object('period',to_jsonb(m),'room',to_jsonb(r))::text FROM hotel.room_maintenance m JOIN hotel.rooms r ON r.id=m.room_id WHERE m.id=?",String.class,id);}
    private void audit(long id,Long actor,String ip,String action,String before,String after){jdbc.update("INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip) VALUES(?,?,'room_maintenance',?,?::jsonb,?::jsonb,?::inet)",actor,action,id,before,after,ip);}
    private void dirty(long room){jdbc.update("UPDATE hotel.rooms SET cleaning='DIRTY',version=version+1 WHERE id=?",room);}
    public MaintenancePeriod create(MaintenanceRoom room,MaintenancePlan plan,long actor,String ip,boolean start){
        long id=jdbc.queryForObject("INSERT INTO hotel.room_maintenance(room_id,starts_on,ends_on,reason,created_by,started_at) VALUES(?,?,?,?,?,CASE WHEN ? THEN clock_timestamp() ELSE NULL END) RETURNING id",
            Long.class,room.id(),plan.startsOn(),plan.endExclusive(),plan.reason(),actor,start);
        if(start)dirty(room.id());audit(id,actor,ip,"MAINTENANCE_CREATED",null,snapshot(id));return period(id,false);
    }
    public MaintenancePeriod activate(MaintenanceRoom room,MaintenancePeriod period){
        String before=snapshot(period.id());dirty(room.id());
        jdbc.update("UPDATE hotel.room_maintenance SET started_at=clock_timestamp(),version=version+1 WHERE id=?",period.id());
        audit(period.id(),null,null,"MAINTENANCE_STARTED",before,snapshot(period.id()));return period(period.id(),false);
    }
    public MaintenancePeriod close(MaintenanceRoom room,MaintenancePeriod period,Long actor,String ip,String kind){
        String before=snapshot(period.id());dirty(room.id());
        jdbc.update("UPDATE hotel.room_maintenance SET active=false,closed_at=clock_timestamp(),closed_by=?,close_kind=?,version=version+1 WHERE id=?",actor,kind,period.id());
        audit(period.id(),actor,ip,"EARLY".equals(kind)?"MAINTENANCE_CLOSED_EARLY":"MAINTENANCE_EXPIRED",before,snapshot(period.id()));return period(period.id(),false);
    }
    public List<Long> due(){return jdbc.queryForList("""
        SELECT m.id FROM hotel.room_maintenance m JOIN hotel.rooms r ON r.id=m.room_id JOIN hotel.branches b ON b.id=r.branch_id
        WHERE m.active AND m.starts_on<=(clock_timestamp() AT TIME ZONE b.timezone)::date
          AND (m.started_at IS NULL OR m.ends_on<=(clock_timestamp() AT TIME ZONE b.timezone)::date)
        ORDER BY m.id
        """,Long.class);}
}
