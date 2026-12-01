package com.Hotel.Module_CheckInCheckOut.repository;

import com.Hotel.Module_CheckInCheckOut.entity.*;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcHousekeepingRoomRepository implements HousekeepingRoomRepository {
    private static final String SELECT="""
        SELECT r.*,
          EXISTS(SELECT 1 FROM hotel.room_maintenance m WHERE m.room_id=r.id AND m.active
            AND m.starts_on<=(clock_timestamp() AT TIME ZONE b.timezone)::date) AS maintained
        FROM hotel.rooms r JOIN hotel.branches b ON b.id=r.branch_id AND b.active AND b.deleted_at IS NULL
        WHERE r.branch_id=? AND r.active AND r.deleted_at IS NULL
        """;
    private final JdbcTemplate jdbc;
    public JdbcHousekeepingRoomRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private HousekeepingRoom map(ResultSet rs,int row)throws SQLException{return new HousekeepingRoom(rs.getLong("id"),rs.getLong("branch_id"),rs.getString("room_number"),rs.getInt("floor"),rs.getString("occupancy"),RoomCleaningStatus.valueOf(rs.getString("cleaning")),rs.getInt("version"),rs.getBoolean("maintained"));}
    public List<HousekeepingRoom> list(long branch,Integer floor,RoomCleaningStatus cleaning){
        var params=new ArrayList<Object>();params.add(branch);String where="";
        if(floor!=null){where+=" AND r.floor=?";params.add(floor);}if(cleaning!=null){where+=" AND r.cleaning=?::hotel.cleaning_status";params.add(cleaning.name());}
        return jdbc.query(SELECT+where,this::map,params.toArray());
    }
    public HousekeepingRoom find(long id,long branch,boolean lock){
        if(lock&&jdbc.query("SELECT r.id FROM hotel.rooms r JOIN hotel.branches b ON b.id=r.branch_id AND b.active AND b.deleted_at IS NULL WHERE r.id=? AND r.branch_id=? AND r.active AND r.deleted_at IS NULL FOR UPDATE OF r",(rs,row)->rs.getLong(1),id,branch).isEmpty())
            throw new StayException(404,"ROOM_NOT_FOUND","Room not found");
        return jdbc.query(SELECT+" AND r.id=?",this::map,branch,id).stream().findFirst().orElseThrow(()->new StayException(404,"ROOM_NOT_FOUND","Room not found"));
    }
    public void saveWithVersion(HousekeepingRoom room,RoomCleaningStatus next){
        int changed=jdbc.update("UPDATE hotel.rooms SET cleaning=?::hotel.cleaning_status,version=version+1 WHERE id=? AND version=?",next.name(),room.id(),room.version());
        if(changed!=1)throw StayException.conflict("STALE_CLEANING_STATUS","Room status changed; reload before retrying.");
    }
}
