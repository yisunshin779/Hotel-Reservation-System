package com.Hotel.Module_DatPhong.entity;

/** Per-reservation contact snapshot used by the staff UC15 guest update operation. */
public record ReservationGuestContact(long reservationId,String code,String status,String fullName,String email,
        String phone,int version,boolean verificationValid) {
    public void requireEditable(Integer expectedVersion,String nextName,String nextEmail,String nextPhone){
        if(expectedVersion==null||expectedVersion<0)throw new IllegalArgumentException("A nonnegative reservation version is required.");
        if(!java.util.Set.of("PENDING_PAYMENT","CONFIRMED","CHECKED_IN").contains(status))
            throw new BookingReadException(409,"RESERVATION_READ_ONLY","The reservation is read-only in its current state.");
        if(version!=expectedVersion)throw new BookingReadException(409,"STALE_RESERVATION_VERSION","The reservation changed; reload before editing.");
        if(nextName==null||nextName.isBlank()||nextName.strip().length()>160)throw new IllegalArgumentException("Guest name is required and must not exceed 160 characters.");
        if("CHECKED_IN".equals(status)&&!fullName.equals(nextName.strip()))
            throw new BookingReadException(409,"PRIMARY_GUEST_LOCKED","The primary guest name is locked after check-in.");
        if(nextEmail!=null&&!nextEmail.isBlank()&&!nextEmail.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))
            throw new IllegalArgumentException("Guest email is invalid.");
        if(nextPhone==null||!nextPhone.matches("^\\+?[0-9][0-9 ().-]{7,24}$"))
            throw new IllegalArgumentException("Guest phone is invalid.");
    }
}
