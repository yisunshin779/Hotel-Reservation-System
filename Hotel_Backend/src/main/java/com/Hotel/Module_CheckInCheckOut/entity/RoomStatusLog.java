package com.Hotel.Module_CheckInCheckOut.entity;
public record RoomStatusLog(long roomId,long actor,RoomCleaningStatus before,RoomCleaningStatus after,int beforeVersion,int afterVersion,String ip) {}
