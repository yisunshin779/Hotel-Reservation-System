package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.util.Map;

public final class WalkInBooking {
    private WalkInBooking(){}
    public record NewGuest(String fullName,String email,String phone,String identityDocument){
        @Override public String toString(){return "NewGuest[redacted]";}
        public BookingPlacement.Guest contact(){return new BookingPlacement.Guest(fullName,email,phone);}
        public NewGuest normalized(){return new NewGuest(clean(fullName),clean(email),clean(phone),clean(identityDocument));}
        public void validate(){
            var errors=new java.util.LinkedHashMap<String,String>();
            BookingPlacement.guestErrors(contact(),false).forEach((key,value)->errors.put(key.replace("guest.","newGuest."),value));
            if(identityDocument==null||identityDocument.isBlank())errors.put("newGuest.identityDocument","Identity document is required for a new walk-in customer.");
            if(!errors.isEmpty())throw new BookingValidationException(errors);
        }
    }
    public record Customer(long id,String fullName,String email,String phone){
        public BookingPlacement.Guest contact(){return new BookingPlacement.Guest(fullName,email,phone);}
    }
    public record Request(BookingPlacement.Draft draft,Long customerId,NewGuest newGuest,BookingPlacement.Guest contact,
        String specialRequests,String promotionCode,BookingPlacement.PaymentMode paymentMode,BigDecimal amountCollected,
        String method,boolean received,boolean checkInNow){}
    public record Receipt(long reservationId,String code,long customerId,String status,BigDecimal total,
        BigDecimal amountCollected,Long paymentId,String checkInUrl){}
    public record Replay(String fingerprint,Receipt receipt,long branchId){}
    public static String clean(String value){return value==null||value.isBlank()?null:value.strip();}
}
