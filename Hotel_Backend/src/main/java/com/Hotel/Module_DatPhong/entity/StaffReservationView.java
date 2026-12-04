package com.Hotel.Module_DatPhong.entity;

import java.time.LocalDate;
import java.util.List;

public final class StaffReservationView {
    private StaffReservationView(){}
    public record Filter(Long branchId,String code,String name,String phone,String email,String status,
        LocalDate checkInFrom,LocalDate checkInTo,LocalDate checkOutFrom,LocalDate checkOutTo,int page){}
    public record Customer(long customerId,String fullName,String email,String phone){}
    public record Type(long roomTypeId,String name,int quantity){}
    public record Item(ReservationView reservation,Customer customer,ReservationView.Guest guest,List<Type> roomTypes){}
    public record Page(List<Item> items,int page,int pageSize,long total){}
    public record CollectionOptions(java.math.BigDecimal minimumAmount,java.math.BigDecimal maximumAmount){}
    public record Detail(ReservationView.Detail detail,Customer customer,int version,boolean readOnly,CollectionOptions collection){}
    public static boolean readOnly(String status){return List.of("CHECKED_OUT","CANCELLED","NO_SHOW").contains(status);}
}
