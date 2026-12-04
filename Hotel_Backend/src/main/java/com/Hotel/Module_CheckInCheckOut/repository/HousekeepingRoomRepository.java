package com.Hotel.Module_CheckInCheckOut.repository;
import com.Hotel.Module_CheckInCheckOut.entity.*;
import java.util.List;
public interface HousekeepingRoomRepository {
    List<HousekeepingRoom> list(long branch,Integer floor,RoomCleaningStatus cleaning);
    HousekeepingRoom find(long id,long branch,boolean lock);
    void saveWithVersion(HousekeepingRoom room,RoomCleaningStatus next);
}
