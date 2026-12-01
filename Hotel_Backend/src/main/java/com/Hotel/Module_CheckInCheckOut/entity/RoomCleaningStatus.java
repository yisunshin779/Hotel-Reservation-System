package com.Hotel.Module_CheckInCheckOut.entity;
public enum RoomCleaningStatus {
    DIRTY,CLEANING,READY;
    public RoomCleaningStatus next(){return switch(this){case DIRTY->CLEANING;case CLEANING->READY;case READY->null;};}
}
