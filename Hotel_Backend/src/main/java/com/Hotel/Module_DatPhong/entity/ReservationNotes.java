package com.Hotel.Module_DatPhong.entity;

public record ReservationNotes(long reservationId,String code,String status,String specialRequests,int version) {
    public void requireEditable(Integer expectedVersion){
        if(expectedVersion==null||expectedVersion<0)throw new IllegalArgumentException("A nonnegative reservation version is required.");
        if(!java.util.Set.of("PENDING_PAYMENT","CONFIRMED","CHECKED_IN").contains(status))
            throw new BookingReadException(409,"RESERVATION_READ_ONLY","The reservation is read-only in its current state.");
        if(version!=expectedVersion)throw new BookingReadException(409,"STALE_RESERVATION_VERSION","The reservation changed; reload before editing notes.");
    }
}
