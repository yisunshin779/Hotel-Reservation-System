package com.Hotel.Module_CheckInCheckOut.repository;

import com.Hotel.Module_CheckInCheckOut.entity.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcRoomStatusLogRepository implements RoomStatusLogRepository {
    private final JdbcTemplate jdbc;
    public JdbcRoomStatusLogRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void add(RoomStatusLog log){jdbc.update("""
        INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
        VALUES(?,'ROOM_CLEANING_STATUS_CHANGED','rooms',?,jsonb_build_object('cleaning',?::text,'version',?::integer),
          jsonb_build_object('cleaning',?::text,'version',?::integer),?::inet)
        """,log.actor(),log.roomId(),log.before().name(),log.beforeVersion(),log.after().name(),log.afterVersion(),log.ip());}
    public boolean appliedStep(long room,RoomCleaningStatus before,int version,RoomCleaningStatus after,long actor){return Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM hotel.audit_logs WHERE action='ROOM_CLEANING_STATUS_CHANGED' AND entity_name='rooms' AND entity_id=? AND actor_id=?
          AND before_data->>'cleaning'=? AND (before_data->>'version')::integer=? AND after_data->>'cleaning'=? AND (after_data->>'version')::integer=?)
        """,Boolean.class,room,actor,before.name(),version,after.name(),version+1));}
}
