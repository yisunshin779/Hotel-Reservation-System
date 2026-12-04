package com.Hotel.Module_CheckInCheckOut.entity;
import java.time.Instant;
public record RoomIssue(long id,long roomId,String roomNumber,int floor,String note,long reportedBy,int roomVersion,Instant reportedAt) {}
