package com.Hotel.Module_CheckInCheckOut.repository;

import com.Hotel.Module_CheckInCheckOut.entity.HousekeepingRoom;
import com.Hotel.Module_CheckInCheckOut.entity.StayException;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcHousekeepingAssignmentRepository {
    public record Worker(long id, String name) {}
    public record Assignment(long id, long roomId, String roomNumber, int floor, String occupancy,
            String cleaningStatus, int version, boolean maintained, long assigneeId, String assigneeName,
            Instant assignedAt, Instant startedAt) {}
    private final JdbcTemplate jdbc;
    public JdbcHousekeepingAssignmentRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Worker> workers(long branch) {
        return jdbc.query("""
            SELECT u.id,u.full_name FROM hotel.users u JOIN hotel.roles role ON role.id=u.role_id
            WHERE u.branch_id=? AND role.code='HOUSEKEEPING' AND u.active AND u.deleted_at IS NULL
              AND (u.locked_until IS NULL OR u.locked_until<=clock_timestamp())
            ORDER BY u.full_name,u.id
            """, (rs,n)->new Worker(rs.getLong(1),rs.getString(2)),branch);
    }
    public boolean validWorker(long branch,long worker) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM hotel.users u JOIN hotel.roles role ON role.id=u.role_id
              WHERE u.id=? AND u.branch_id=? AND role.code='HOUSEKEEPING' AND u.active AND u.deleted_at IS NULL
                AND (u.locked_until IS NULL OR u.locked_until<=clock_timestamp()))
            """,Boolean.class,worker,branch));
    }
    public List<Assignment> list(long branch,Long assignee) {
        String sql="""
            SELECT a.id,a.room_id,r.room_number,r.floor,r.occupancy,r.cleaning::text AS cleaning,
              r.version,EXISTS(SELECT 1 FROM hotel.room_maintenance m WHERE m.room_id=r.id AND m.active
                AND m.starts_on<=(clock_timestamp() AT TIME ZONE b.timezone)::date) AS maintained,
              a.assignee_id,u.full_name,a.assigned_at,a.started_at
            FROM hotel.housekeeping_assignments a JOIN hotel.rooms r ON r.id=a.room_id
            JOIN hotel.branches b ON b.id=r.branch_id JOIN hotel.users u ON u.id=a.assignee_id
            WHERE r.branch_id=? AND b.active AND b.deleted_at IS NULL AND r.active AND r.deleted_at IS NULL
              AND r.cleaning<>'READY' AND a.completed_at IS NULL AND a.cancelled_at IS NULL
            """+(assignee==null?"":" AND a.assignee_id=?")+" ORDER BY a.assigned_at DESC,a.id DESC";
        return jdbc.query(sql,(rs,n)->new Assignment(rs.getLong("id"),rs.getLong("room_id"),rs.getString("room_number"),
            rs.getInt("floor"),rs.getString("occupancy"),rs.getString("cleaning"),rs.getInt("version"),
            rs.getBoolean("maintained"),rs.getLong("assignee_id"),rs.getString("full_name"),
            rs.getTimestamp("assigned_at").toInstant(),rs.getTimestamp("started_at")==null?null:rs.getTimestamp("started_at").toInstant()),
            assignee==null?new Object[]{branch}:new Object[]{branch,assignee});
    }
    public Long assignee(long room) {
        return jdbc.query("SELECT assignee_id FROM hotel.housekeeping_assignments WHERE room_id=? AND completed_at IS NULL AND cancelled_at IS NULL",
            (rs,n)->rs.getLong(1),room).stream().findFirst().orElse(null);
    }
    public void assign(HousekeepingRoom room,long worker,long assigner) {
        var existing=jdbc.query("""
            SELECT id,started_at FROM hotel.housekeeping_assignments
            WHERE room_id=? AND completed_at IS NULL AND cancelled_at IS NULL FOR UPDATE
            """,(rs,n)->new Object[]{rs.getLong(1),rs.getTimestamp(2)},room.id());
        if(!existing.isEmpty()) {
            Object[] old=existing.get(0);
            if(old[1]!=null && room.cleaning()==com.Hotel.Module_CheckInCheckOut.entity.RoomCleaningStatus.CLEANING)
                throw StayException.conflict("CLEANING_ALREADY_STARTED","Không thể đổi nhân viên khi phòng đang dọn.");
            jdbc.update("UPDATE hotel.housekeeping_assignments SET cancelled_at=clock_timestamp() WHERE id=?",old[0]);
        }
        jdbc.update("INSERT INTO hotel.housekeeping_assignments(room_id,assignee_id,assigned_by,room_version) VALUES(?,?,?,?)",
            room.id(),worker,assigner,room.version());
    }
    public void started(long room,long worker) {
        jdbc.update("UPDATE hotel.housekeeping_assignments SET started_at=clock_timestamp() WHERE room_id=? AND assignee_id=? AND started_at IS NULL AND completed_at IS NULL AND cancelled_at IS NULL",room,worker);
    }
    public void completed(long room,long worker) {
        jdbc.update("UPDATE hotel.housekeeping_assignments SET completed_at=clock_timestamp() WHERE room_id=? AND assignee_id=? AND completed_at IS NULL AND cancelled_at IS NULL",room,worker);
    }
}
