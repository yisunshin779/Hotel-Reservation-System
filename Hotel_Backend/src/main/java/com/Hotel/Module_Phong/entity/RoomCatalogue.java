package com.Hotel.Module_Phong.entity;

import java.time.LocalDate;

public final class RoomCatalogue {
    private RoomCatalogue(){}
    public enum Kind { ROOM, ROOM_TYPE }
    public record Target(Kind kind,long id,long branchId,long roomTypeId,String label,boolean active,LocalDate today,long version,
        Integer floor,String roomTypeName,String viewDirection,Integer capacity,java.math.BigDecimal basePrice,
        java.math.BigDecimal areaM2,String bedType,int roomCount,String liveStatus){
        public Target(Kind kind,long id,long branchId,long roomTypeId,String label,boolean active,LocalDate today,long version){
            this(kind,id,branchId,roomTypeId,label,active,today,version,null,null,null,null,null,null,null,0,active?"AVAILABLE":"INACTIVE");
        }
    }
    public record Booking(long id,String code,String status,LocalDate checkIn,LocalDate checkOut){}
    public record Result(Kind kind,long id,long branchId,boolean active,boolean changed){}
    public record TypeDraft(String name,String description,int capacity,java.math.BigDecimal basePrice,java.math.BigDecimal areaM2,
        String bedType,String amenities,String viewDescription,java.util.List<String> images,Long expectedVersion){}
    public record RoomDraft(String roomNumber,Integer floor,long roomTypeId,String viewDirection,Long expectedVersion){}
    public record Detail(Target target,TypeDraft roomType,RoomDraft room){}
}
