package com.Hotel.Module_ChiNhanh.entity;

import com.Hotel.Module_DatPhong.entity.BookingReadException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * OC-30.02 / UC30 2a: deactivation is refused and the reservations that block it are listed. Keeps the
 * existing 409 code BRANCH_HAS_ACTIVE_RESERVATIONS; the list is added to the response body.
 */
public class BranchDeactivationBlockedException extends BookingReadException {
    public static final String CODE="BRANCH_HAS_ACTIVE_RESERVATIONS";
    /** blockReason: IN_HOUSE for a CHECKED_IN stay (any arrival date), UPCOMING for a live booking arriving today or later. */
    public record BlockingReservation(long id,String code,String status,String blockReason,LocalDate checkIn,LocalDate checkOut,Instant holdExpiresAt) {}
    private final List<BlockingReservation> reservations;private final long total;
    public BranchDeactivationBlockedException(List<BlockingReservation> reservations,long total){
        super(409,CODE,"Chi nhánh còn khách đang lưu trú hoặc đơn sắp đến cần được phục vụ.");
        this.reservations=List.copyOf(reservations);this.total=total;
    }
    public List<BlockingReservation> reservations(){return reservations;}
    public long total(){return total;}
}
