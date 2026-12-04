package com.Hotel.Module_CheckInCheckOut.repository;

import com.Hotel.Module_CheckInCheckOut.entity.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcRoomIssueRepository implements RoomIssueRepository {
    private final JdbcTemplate jdbc;
    public JdbcRoomIssueRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public RoomIssue add(HousekeepingRoom room,long reporter,String note,String ip){
        // Serialize branch inserts through commit so a reception cursor cannot skip a late commit with a lower id.
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended('housekeeping-issues:'||?::text,0))",rs->{},room.branchId());
        long id=jdbc.queryForObject("INSERT INTO hotel.room_issues(room_id,reported_by,room_version,note) VALUES(?,?,?,?) RETURNING id",Long.class,room.id(),reporter,room.version(),note);
        jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,after_data,ip)
            VALUES(?,'ROOM_ISSUE_REPORTED','room_issues',?,jsonb_build_object('roomId',?::bigint,'roomVersion',?::integer),?::inet)
            """,reporter,id,room.id(),room.version(),ip);
        return jdbc.queryForObject("SELECT reported_at FROM hotel.room_issues WHERE id=?",(rs,row)->new RoomIssue(id,room.id(),room.number(),room.floor(),note,reporter,room.version(),rs.getTimestamp(1).toInstant()),id);
    }
    public List<RoomIssue> findByBranch(long branch,long afterId,int limit){return jdbc.query("""
        SELECT i.*,r.room_number,r.floor FROM hotel.room_issues i JOIN hotel.rooms r ON r.id=i.room_id
        WHERE r.branch_id=? AND i.id>? ORDER BY i.id LIMIT ?
        """,(rs,row)->new RoomIssue(rs.getLong("id"),rs.getLong("room_id"),rs.getString("room_number"),rs.getInt("floor"),rs.getString("note"),rs.getLong("reported_by"),rs.getInt("room_version"),rs.getTimestamp("reported_at").toInstant()),branch,afterId,limit);}
}
