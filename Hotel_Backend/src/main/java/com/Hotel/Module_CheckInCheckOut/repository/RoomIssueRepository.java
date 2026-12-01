package com.Hotel.Module_CheckInCheckOut.repository;
import com.Hotel.Module_CheckInCheckOut.entity.*;
import java.util.List;
public interface RoomIssueRepository {
    RoomIssue add(HousekeepingRoom room,long reporter,String note,String ip);
    List<RoomIssue> findByBranch(long branch,long afterId,int limit);
}
