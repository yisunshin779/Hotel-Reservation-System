package com.Hotel.Module_CheckInCheckOut.repository;
import com.Hotel.Module_CheckInCheckOut.entity.*;
public interface RoomStatusLogRepository {
    void add(RoomStatusLog log);
    boolean appliedStep(long room,RoomCleaningStatus before,int version,RoomCleaningStatus after,long actor);
}
