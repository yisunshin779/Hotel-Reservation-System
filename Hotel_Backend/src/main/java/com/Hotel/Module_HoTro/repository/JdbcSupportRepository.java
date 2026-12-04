package com.Hotel.Module_HoTro.repository;

import com.Hotel.Module_HoTro.entity.SupportRequest;
import com.Hotel.Module_HoTro.entity.SupportRequest.SupportException;
import com.Hotel.Module_HoTro.entity.SupportReply;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcSupportRepository implements SupportRepository {
    private final JdbcTemplate jdbc;
    public JdbcSupportRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public Reservation owned(long customer,String code,boolean lock){return jdbc.query("SELECT id,code,customer_id,branch_id FROM hotel.reservations WHERE customer_id=? AND code=?"+(lock?" FOR UPDATE":""),
        (rs,row)->new Reservation(rs.getLong(1),rs.getString(2),rs.getLong(3),rs.getLong(4)),customer,code).stream().findFirst()
        .orElseThrow(()->new SupportException(404,"RESERVATION_NOT_FOUND","Reservation not found in your bookings.",Map.of(),null));}
    public Optional<Long> openSameType(long reservation,SupportRequest.Type type){return jdbc.query("SELECT id FROM hotel.support_requests WHERE reservation_id=? AND category=? AND status<>'RESOLVED' ORDER BY id LIMIT 1",
        (rs,row)->rs.getLong(1),reservation,type.name()).stream().findFirst();}
    private static final String SELECT="SELECT s.*,r.code FROM hotel.support_requests s JOIN hotel.reservations r ON r.id=s.reservation_id ";
    private SupportRequest map(ResultSet rs,int row)throws SQLException{
        var resolved=rs.getTimestamp("resolved_at");return new SupportRequest(rs.getLong("id"),rs.getString("code"),rs.getString("category"),
            rs.getString("title"),rs.getString("content"),rs.getString("status"),rs.getTimestamp("created_at").toInstant(),resolved==null?null:resolved.toInstant());
    }
    public SupportRequest create(Reservation reservation,SupportRequest.Draft draft,long actor,String ip){
        // Serialize inserts through commit within a branch so the reception cursor cannot miss a lower id committed later.
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('support-requests:'||?::text,0))",rs->{},reservation.branchId());
        long id=jdbc.queryForObject("INSERT INTO hotel.support_requests(reservation_id,category,title,content) VALUES(?,?,?,?) RETURNING id",Long.class,
            reservation.id(),draft.type().name(),draft.title(),draft.content());
        jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,after_data,ip)
            VALUES(?,'SUPPORT_REQUEST_CREATED','support_requests',?,jsonb_build_object('reservationId',?::bigint,'type',?::text,'status','NEW'),?::inet)
            """,actor,id,reservation.id(),draft.type().name(),ip);
        return jdbc.queryForObject(SELECT+"WHERE s.id=?",this::map,id);
    }
    public List<SupportRequest> ownedRequests(long customer,String code){return jdbc.query(SELECT+"WHERE r.customer_id=? AND r.code=? ORDER BY s.id",this::map,customer,code);}
    public List<SupportRequest> receptionRequests(long branch,long afterId,int limit){return jdbc.query(SELECT+"WHERE r.branch_id=? AND s.id>? ORDER BY s.id LIMIT ?",this::map,branch,afterId,limit);}
    public java.time.Instant now(){return jdbc.queryForObject("SELECT clock_timestamp()",java.sql.Timestamp.class).toInstant();}
    public SupportRequest lockRequest(long id,Long customer,Long branch){
        var args=new ArrayList<Object>();args.add(id);String scope="";
        if(customer!=null){scope+=" AND r.customer_id=?";args.add(customer);}
        if(branch!=null){scope+=" AND r.branch_id=?";args.add(branch);}
        // Same order as creation: reservation before support row, with scope checked in the parent query.
        var parent=jdbc.query("SELECT r.id FROM hotel.reservations r JOIN hotel.support_requests s ON s.reservation_id=r.id WHERE s.id=?"+scope+" FOR UPDATE OF r",(rs,row)->rs.getLong(1),args.toArray());
        if(parent.isEmpty())throw new SupportException(404,"SUPPORT_NOT_FOUND","Support request not found within your scope.",Map.of(),null);
        return jdbc.queryForObject(SELECT+"WHERE s.id=? FOR UPDATE OF s",this::map,id);
    }
    public SupportRequest transition(SupportRequest before,String status,java.time.Instant resolvedAt,long actor,String reason,String ip){
        long branch=jdbc.queryForObject("SELECT r.branch_id FROM hotel.reservations r JOIN hotel.support_requests s ON s.reservation_id=r.id WHERE s.id=?",Long.class,before.id());
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('support-requests:'||?::text,0))",rs->{},branch);
        jdbc.update("UPDATE hotel.support_requests SET status=?,resolved_at=? WHERE id=?",status,resolvedAt==null?null:java.sql.Timestamp.from(resolvedAt),before.id());
        jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
            VALUES(?,?,'support_requests',?,jsonb_build_object('status',?::text,'resolvedAt',?::text),
              jsonb_build_object('status',?::text,'resolvedAt',?::text,'reason',?::text),?::inet)
            """,actor,"RESOLVED".equals(status)?"SUPPORT_REQUEST_RESOLVED":"SUPPORT_REQUEST_REOPENED",before.id(),before.status(),
            before.resolvedAt()==null?null:before.resolvedAt().toString(),status,resolvedAt==null?null:resolvedAt.toString(),reason,ip);
        return jdbc.queryForObject(SELECT+"WHERE s.id=?",this::map,before.id());
    }
    public SupportReply recordReply(SupportRequest before,long actor,String message,String ip){
        long branch=jdbc.queryForObject("SELECT r.branch_id FROM hotel.reservations r WHERE r.code=?",Long.class,before.reservationCode());
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('support-requests:'||?::text,0))",rs->{},branch);
        String status="NEW".equals(before.status())||"REOPENED".equals(before.status())?"PROCESSING":before.status();
        if(!status.equals(before.status()))jdbc.update("UPDATE hotel.support_requests SET status=? WHERE id=?",status,before.id());
        long replyId=jdbc.queryForObject("""
            INSERT INTO hotel.support_replies(request_id,author_user_id,message) VALUES(?,?,?) RETURNING id
            """,Long.class,before.id(),actor,message);
        jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
            VALUES(?,'SUPPORT_REPLY_CREATED','support_replies',?,jsonb_build_object('requestId',?::bigint,'status',?::text),
              jsonb_build_object('requestId',?::bigint,'status',?::text,'messageLength',?::integer),?::inet)
            """,actor,replyId,before.id(),before.status(),before.id(),status,message.codePointCount(0,message.length()),ip);
        jdbc.update("""
            INSERT INTO hotel.reservation_notice_requests(reservation_id,event_key,subject,message)
            SELECT r.id,?,'A reply was added to your support request',?
            FROM hotel.reservations r WHERE r.code=?
            ""","support-reply:"+replyId,
            "There is a new reply to your support request for reservation "+before.reservationCode()+" ("+before.title()+"). Sign in to view it.",
            before.reservationCode());
        return jdbc.queryForObject("SELECT id,request_id,message,created_at FROM hotel.support_replies WHERE id=?",
            (rs,row)->new SupportReply(rs.getLong("id"),rs.getLong("request_id"),rs.getString("message"),rs.getTimestamp("created_at").toInstant()),replyId);
    }
    public List<SupportReply> replies(long requestId,Long customer,Long branch){
        var args=new ArrayList<Object>();args.add(requestId);String scope="";
        if(customer!=null){scope+=" AND r.customer_id=?";args.add(customer);}
        if(branch!=null){scope+=" AND r.branch_id=?";args.add(branch);}
        var found=jdbc.query("""
            SELECT p.id,p.request_id,p.message,p.created_at
            FROM hotel.support_replies p JOIN hotel.support_requests s ON s.id=p.request_id
            JOIN hotel.reservations r ON r.id=s.reservation_id WHERE p.request_id=?
            """+scope+" ORDER BY p.id",(rs,row)->new SupportReply(rs.getLong("id"),rs.getLong("request_id"),
                rs.getString("message"),rs.getTimestamp("created_at").toInstant()),args.toArray());
        if(found.isEmpty()&&!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM hotel.support_requests s JOIN hotel.reservations r ON r.id=s.reservation_id
              WHERE s.id=?
            """+scope+")",Boolean.class,args.toArray())))
            throw new SupportException(404,"SUPPORT_NOT_FOUND","Support request not found within your scope.",Map.of(),null);
        return found;
    }
    public List<Event> events(long branch,long afterEventId,int limit){return jdbc.query("""
        SELECT a.id,coalesce((a.after_data->>'requestId')::bigint,a.entity_id) AS request_id,
          a.action,a.after_data->>'status' AS status,a.after_data->>'reason' AS reason,a.recorded_at
        FROM hotel.audit_logs a
        LEFT JOIN hotel.support_requests s ON a.entity_name='support_requests' AND s.id=a.entity_id
        LEFT JOIN hotel.support_replies p ON a.entity_name='support_replies' AND p.id=a.entity_id
        JOIN hotel.reservations r ON r.id=coalesce(s.reservation_id,(SELECT sr.reservation_id FROM hotel.support_requests sr WHERE sr.id=p.request_id))
        WHERE ((a.entity_name='support_requests' AND a.action IN ('SUPPORT_REQUEST_CREATED','SUPPORT_REQUEST_RESOLVED','SUPPORT_REQUEST_REOPENED'))
          OR (a.entity_name='support_replies' AND a.action='SUPPORT_REPLY_CREATED'))
          AND r.branch_id=? AND a.id>? ORDER BY a.id LIMIT ?
        """,(rs,row)->new Event(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getTimestamp(6).toInstant()),branch,afterEventId,limit);}
}
