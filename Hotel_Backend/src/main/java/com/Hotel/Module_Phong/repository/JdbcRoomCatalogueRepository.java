package com.Hotel.Module_Phong.repository;

import com.Hotel.Module_Phong.entity.*;
import com.Hotel.Module_Phong.entity.RoomCatalogue.*;
import com.Hotel.Module_NhatKy.repository.AuditRequestMetadata;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcRoomCatalogueRepository implements RoomCatalogueRepository {
    private final JdbcTemplate jdbc;private final NamedParameterJdbcTemplate named;private final com.fasterxml.jackson.databind.ObjectMapper json;
    public JdbcRoomCatalogueRepository(JdbcTemplate jdbc,com.fasterxml.jackson.databind.ObjectMapper json){this.jdbc=jdbc;this.named=new NamedParameterJdbcTemplate(jdbc);this.json=json;}
    private static String table(Kind kind){return kind==Kind.ROOM?"rooms":"room_types";}
    private static String fields(Kind kind){
        if (kind == Kind.ROOM) {
            return """
                SELECT t.id,t.branch_id,t.room_type_id,t.room_number,t.active,t.version,
                  (clock_timestamp() AT TIME ZONE b.timezone)::date AS today,
                  t.floor,rt.name AS room_type_name,coalesce(t.view_direction,rt.view_description,'') AS view_dir,
                  rt.capacity,rt.base_price,rt.area_m2,coalesce(rt.bed_type,'') AS bed_type,
                  0 AS room_count,
                  CASE
                    WHEN NOT t.active THEN 'INACTIVE'
                    WHEN EXISTS(SELECT 1 FROM hotel.room_maintenance m WHERE m.room_id=t.id AND m.active
                      AND (clock_timestamp() AT TIME ZONE b.timezone)::date BETWEEN m.starts_on AND m.ends_on) THEN 'MAINTENANCE'
                    WHEN t.occupancy='OCCUPIED' OR EXISTS(SELECT 1 FROM hotel.room_assignments a WHERE a.room_id=t.id AND a.released_at IS NULL) THEN 'OCCUPIED'
                    WHEN t.cleaning='CLEANING' THEN 'CLEANING'
                    WHEN t.cleaning='DIRTY' THEN 'DIRTY'
                    ELSE 'AVAILABLE'
                  END AS live_status
                FROM hotel.rooms t
                JOIN hotel.branches b ON b.id=t.branch_id
                JOIN hotel.room_types rt ON rt.id=t.room_type_id
                WHERE t.deleted_at IS NULL AND b.deleted_at IS NULL
                """;
        }
        return """
            SELECT t.id,t.branch_id,t.id AS room_type_id,t.name AS room_number,t.active,t.version,
              (clock_timestamp() AT TIME ZONE b.timezone)::date AS today,
              CAST(NULL AS integer) AS floor,t.name AS room_type_name,coalesce(t.view_description,'') AS view_dir,
              t.capacity,t.base_price,t.area_m2,coalesce(t.bed_type,'') AS bed_type,
              (SELECT count(*) FROM hotel.rooms r WHERE r.room_type_id=t.id AND r.deleted_at IS NULL AND r.active)::integer AS room_count,
              CASE WHEN t.active THEN 'ACTIVE' ELSE 'INACTIVE' END AS live_status
            FROM hotel.room_types t
            JOIN hotel.branches b ON b.id=t.branch_id
            WHERE t.deleted_at IS NULL AND b.deleted_at IS NULL
            """;
    }
    private org.springframework.jdbc.core.RowMapper<Target> mapper(Kind kind){
        return (rs,row)->new Target(kind,rs.getLong("id"),rs.getLong("branch_id"),rs.getLong("room_type_id"),
            rs.getString("room_number"),rs.getBoolean("active"),rs.getDate("today").toLocalDate(),rs.getLong("version"),
            rs.getObject("floor",Integer.class),rs.getString("room_type_name"),rs.getString("view_dir"),
            rs.getObject("capacity",Integer.class),rs.getBigDecimal("base_price"),rs.getBigDecimal("area_m2"),
            rs.getString("bed_type"),rs.getInt("room_count"),rs.getString("live_status"));
    }
    public Target target(Kind kind,long id,boolean lock){return jdbc.query(fields(kind)+" AND t.id=?"+(lock?" FOR UPDATE OF t":""),mapper(kind),id).stream().findFirst()
        .orElseThrow(()->new RoomCatalogueException(404,"ROOM_CATALOGUE_NOT_FOUND","Room or room type does not exist.",Map.of()));}
    public List<Target> list(Kind kind,long branch){
        String order = kind == Kind.ROOM
            ? " ORDER BY coalesce(t.floor,0),length(t.room_number),t.room_number,t.id"
            : " ORDER BY t.base_price,t.id";
        return jdbc.query(fields(kind)+" AND t.branch_id=?"+order,mapper(kind),branch);
    }
    private static final String PARENTS="""
        SELECT r.id FROM hotel.reservations r WHERE r.status IN ('PENDING_PAYMENT','CONFIRMED','CHECKED_IN') AND (
          EXISTS(SELECT 1 FROM hotel.reservation_details d WHERE d.reservation_id=r.id AND d.room_type_id=? AND (r.check_out>? OR r.status='CHECKED_IN'))
          OR EXISTS(SELECT 1 FROM hotel.stay_inventory_movements m WHERE m.reservation_id=r.id AND m.room_type_id=? AND m.stay_date>=?)
          OR EXISTS(SELECT 1 FROM hotel.room_assignments a JOIN hotel.reservation_details d ON d.id=a.reservation_detail_id
            JOIN hotel.rooms p ON p.id=a.room_id WHERE d.reservation_id=r.id AND p.room_type_id=? AND a.released_at IS NULL))
        ORDER BY r.id
        """;
    public List<Long> demandParents(long type,LocalDate today,boolean lock){return jdbc.queryForList(PARENTS+(lock?" FOR UPDATE OF r":""),Long.class,type,today,type,today,type);}
    public void lockType(long type){jdbc.queryForList("SELECT pg_advisory_xact_lock(7101,?::integer)",type);}
    private final org.springframework.jdbc.core.RowMapper<Booking> booking=(rs,row)->new Booking(rs.getLong("id"),rs.getString("code"),rs.getString("status"),rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate());
    private static final String LIVE="(r.status IN ('CONFIRMED','CHECKED_IN') OR (r.status='PENDING_PAYMENT' AND r.hold_expires_at>now()))";
    public List<Booking> relatedType(long type,LocalDate today){
        return jdbc.query("SELECT r.id,r.code,r.status,r.check_in,r.check_out FROM hotel.reservations r WHERE "+LIVE+"""
            AND (EXISTS(SELECT 1 FROM hotel.reservation_details d WHERE d.reservation_id=r.id AND d.room_type_id=? AND (r.check_out>? OR r.status='CHECKED_IN'))
             OR EXISTS(SELECT 1 FROM hotel.stay_inventory_movements m WHERE m.reservation_id=r.id AND m.room_type_id=? AND m.stay_date>=? AND m.quantity_delta>0)
             OR EXISTS(SELECT 1 FROM hotel.room_assignments a JOIN hotel.reservation_details d ON d.id=a.reservation_detail_id JOIN hotel.rooms p ON p.id=a.room_id
               WHERE d.reservation_id=r.id AND p.room_type_id=? AND a.released_at IS NULL)) ORDER BY r.id
            """,booking,type,today,type,today,type);
    }
    public List<Booking> assigned(long room){return jdbc.query("SELECT DISTINCT r.id,r.code,r.status,r.check_in,r.check_out FROM hotel.room_assignments a JOIN hotel.reservation_details d ON d.id=a.reservation_detail_id JOIN hotel.reservations r ON r.id=d.reservation_id WHERE a.room_id=? AND a.released_at IS NULL AND "+LIVE+" ORDER BY r.id",booking,room);}
    public List<LocalDate> deficitDates(long type,LocalDate today){
        return jdbc.queryForList("""
            WITH days AS (
              SELECT n.stay_date FROM hotel.reservation_nights n WHERE n.room_type_id=? AND n.stay_date>=?
              UNION SELECT m.stay_date FROM hotel.stay_inventory_movements m WHERE m.room_type_id=? AND m.stay_date>=?)
            SELECT stay_date FROM days WHERE hotel.available_count(?,stay_date)<0 ORDER BY stay_date
            """,java.sql.Date.class,type,today,type,today,type).stream().map(java.sql.Date::toLocalDate).toList();
    }
    public List<Booking> affected(long type,List<LocalDate> dates){return named.query("""
        WITH quantities AS (
          SELECT d.reservation_id,n.stay_date,n.quantity::bigint AS quantity FROM hotel.reservation_nights n
          JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id WHERE n.room_type_id=:type AND n.stay_date IN (:dates)
          UNION ALL SELECT m.reservation_id,m.stay_date,m.quantity_delta::bigint FROM hotel.stay_inventory_movements m
          JOIN hotel.reservations r ON r.id=m.reservation_id WHERE m.room_type_id=:type AND m.stay_date IN (:dates) AND r.status IN ('CONFIRMED','CHECKED_IN')),
        demand AS (SELECT reservation_id,stay_date FROM quantities GROUP BY reservation_id,stay_date HAVING sum(quantity)>0)
        SELECT r.id,r.code,r.status,r.check_in,r.check_out FROM hotel.reservations r WHERE
          (r.status IN ('CONFIRMED','CHECKED_IN') OR (r.status='PENDING_PAYMENT' AND r.hold_expires_at>now()))
          AND EXISTS(SELECT 1 FROM demand d WHERE d.reservation_id=r.id) ORDER BY r.id
        """,Map.of("type",type,"dates",dates),booking);}
    public String snapshot(Target target){return jdbc.queryForObject("SELECT to_jsonb(t)::text FROM hotel."+table(target.kind())+" t WHERE id=?",String.class,target.id());}
    public void deactivate(Target target){jdbc.update("UPDATE hotel."+table(target.kind())+" SET active=false,version=version+1"+" WHERE id=?",target.id());}
    public void audit(Target target,long actor,String before){jdbc.update("INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip) VALUES(?,?,?, ?,?::jsonb,?::jsonb,?::inet)",actor,target.kind()==Kind.ROOM?"ROOM_DEACTIVATED":"ROOM_TYPE_DEACTIVATED",table(target.kind()),target.id(),before,snapshot(target),AuditRequestMetadata.remoteAddress());}
    public void requireBranch(long branch){if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM hotel.branches WHERE id=? AND deleted_at IS NULL)",Boolean.class,branch)))throw new RoomCatalogueException(404,"BRANCH_NOT_FOUND","Branch does not exist.",Map.of());}
    public Detail detail(Kind kind,long id){
        var target=target(kind,id,false);
        if(kind==Kind.ROOM)return jdbc.queryForObject("SELECT * FROM hotel.rooms WHERE id=?",(rs,row)->new Detail(target,null,new RoomDraft(rs.getString("room_number"),rs.getInt("floor"),rs.getLong("room_type_id"),rs.getString("view_direction"),rs.getLong("version"))),id);
        return jdbc.queryForObject("SELECT * FROM hotel.room_types WHERE id=?",(rs,row)->new Detail(target,new TypeDraft(rs.getString("name"),rs.getString("description"),rs.getInt("capacity"),rs.getBigDecimal("base_price"),rs.getBigDecimal("area_m2"),rs.getString("bed_type"),rs.getString("amenities"),rs.getString("view_description"),Arrays.asList((String[])rs.getArray("images").getArray()),rs.getLong("version")),null),id);
    }
    public boolean nameUsed(long branch,String name,long except){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM hotel.room_types WHERE branch_id=? AND name=? AND id<>?)",Boolean.class,branch,name,except));}
    public boolean numberUsed(long branch,String number,long except){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM hotel.rooms WHERE branch_id=? AND room_number=? AND id<>?)",Boolean.class,branch,number,except));}
    public boolean hasRoomHistory(long room){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM hotel.room_assignments WHERE room_id=?)",Boolean.class,room));}
    public List<Booking> capacityConflicts(long type,int capacity,LocalDate today){return jdbc.query("SELECT r.id,r.code,r.status,r.check_in,r.check_out FROM hotel.reservations r WHERE "+LIVE+"""
        AND (r.check_out>? OR r.status='CHECKED_IN') AND EXISTS(SELECT 1 FROM hotel.reservation_details d WHERE d.reservation_id=r.id AND d.room_type_id=?)
        AND r.guest_count>(SELECT sum(d.quantity::bigint*CASE WHEN d.room_type_id=? THEN ? ELSE t.capacity END)
          FROM hotel.reservation_details d JOIN hotel.room_types t ON t.id=d.room_type_id WHERE d.reservation_id=r.id) ORDER BY r.id
        """,booking,today,type,type,capacity);}
    private String images(TypeDraft draft){try{return json.writeValueAsString(draft.images());}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new java.io.UncheckedIOException(e);}}
    public long saveType(long branch,Long id,TypeDraft d){
        if(id==null)return jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,description,capacity,base_price,area_m2,bed_type,amenities,view_description,images) VALUES(?,?,?,?,?,?,?,?,?,ARRAY(SELECT jsonb_array_elements_text(?::jsonb))) RETURNING id",Long.class,branch,d.name(),d.description(),d.capacity(),d.basePrice(),d.areaM2(),d.bedType(),d.amenities(),d.viewDescription(),images(d));
        jdbc.update("UPDATE hotel.room_types SET name=?,description=?,capacity=?,base_price=?,area_m2=?,bed_type=?,amenities=?,view_description=?,images=ARRAY(SELECT jsonb_array_elements_text(?::jsonb)),version=version+1 WHERE id=?",d.name(),d.description(),d.capacity(),d.basePrice(),d.areaM2(),d.bedType(),d.amenities(),d.viewDescription(),images(d),id);return id;
    }
    public long saveRoom(long branch,Long id,RoomDraft d){
        if(id==null)return jdbc.queryForObject("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number,floor,view_direction) VALUES(?,?,?,?,?) RETURNING id",Long.class,branch,d.roomTypeId(),d.roomNumber(),d.floor(),d.viewDirection());
        jdbc.update("UPDATE hotel.rooms SET room_type_id=?,room_number=?,floor=?,view_direction=?,version=version+1 WHERE id=?",d.roomTypeId(),d.roomNumber(),d.floor(),d.viewDirection(),id);return id;
    }
    public void auditSaved(Target target,long actor,String before,boolean created){jdbc.update("INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip) VALUES(?,?,?,?,?::jsonb,?::jsonb,?::inet)",actor,(target.kind()==Kind.ROOM?"ROOM_":"ROOM_TYPE_")+(created?"CREATED":"UPDATED"),table(target.kind()),target.id(),before,snapshot(target),AuditRequestMetadata.remoteAddress());}
}
