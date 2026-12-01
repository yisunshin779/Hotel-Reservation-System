package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class BookingPlacement {
    private BookingPlacement() {}
    public enum PaymentMode { FULL, DEPOSIT, PAY_AT_HOTEL }
    public record Item(long roomTypeId,int quantity) {}
    public record Draft(long branchId,LocalDate checkIn,LocalDate checkOut,int guestCount,List<Item> items) {}
    public record Guest(String fullName,String email,String phone) {}
    public record Request(Draft draft,Guest guest,String specialRequests,String promotionCode,PaymentMode paymentMode) {}
    public record Room(long roomTypeId,int quantity,int available,BigDecimal subtotal,List<RoomOffer.NightPrice> nights,CancellationPolicy policy) {}
    public record Quote(Draft draft,List<Room> rooms,PromotionQuote promotion,BigDecimal subtotal,BigDecimal total,
            PaymentMode paymentMode,BigDecimal plannedAmount,String quoteToken) {}
    public record Receipt(long reservationId,String code,String status,Instant holdExpiresAt,Quote quote,Guest guest,String specialRequests) {}
    public static Map<String,String> guestErrors(Guest guest) {
        return guestErrors(guest,true);
    }
    public static Map<String,String> guestErrors(Guest guest,boolean emailRequired) {
        var errors=new java.util.LinkedHashMap<String,String>();
        if(guest==null || guest.fullName()==null || guest.fullName().isBlank() || guest.fullName().length()>160)
            errors.put("guest.fullName","Họ tên người ở bắt buộc, tối đa 160 ký tự.");
        if((emailRequired && (guest==null || guest.email()==null || guest.email().isBlank()))
                || (guest!=null && guest.email()!=null && !guest.email().isBlank() && (guest.email().length()>254
                || !guest.email().matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))))errors.put("guest.email","Email liên hệ không hợp lệ.");
        if(guest==null || guest.phone()==null || guest.phone().length()>25 || !guest.phone().matches("^\\+?[0-9][0-9 ().-]{7,24}$"))
            errors.put("guest.phone","Số điện thoại liên hệ không hợp lệ.");
        return Map.copyOf(errors);
    }
}
