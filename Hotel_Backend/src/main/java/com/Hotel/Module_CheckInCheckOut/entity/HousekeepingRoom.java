package com.Hotel.Module_CheckInCheckOut.entity;

public record HousekeepingRoom(long id,long branchId,String number,int floor,String occupancy,RoomCleaningStatus cleaning,
        int version,boolean maintained) {
    public enum Status { READY,OCCUPIED,PENDING_CLEANING,CLEANING,MAINTENANCE }
    public Status status(){
        if("OCCUPIED".equals(occupancy))return Status.OCCUPIED;
        if(maintained)return Status.MAINTENANCE;
        return switch(cleaning){case DIRTY->Status.PENDING_CLEANING;case CLEANING->Status.CLEANING;case READY->Status.READY;};
    }
    public void requireCleanable(){
        if(!"VACANT".equals(occupancy))throw StayException.conflict("ROOM_OCCUPIED","Cleaning status can only be updated for a vacant room");
        if(maintained)throw StayException.conflict("ROOM_MAINTENANCE","Cần kết thúc khoảng bảo trì trước khi thực hiện quy trình vệ sinh.");
    }
    public void requireIssueReport(){
        requireCleanable();
        if(cleaning!=RoomCleaningStatus.CLEANING)throw StayException.conflict("ROOM_NOT_BEING_CLEANED","Chỉ báo sự cố khi phòng đang được vệ sinh.");
    }
}
