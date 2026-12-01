package com.Hotel.Module_DanhGia.entity;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** UC12: creation has a 30-day window; edits use the original submission's 7-day window. */
public record ReviewEligibility(long customerId,String reservationStatus,LocalDate checkOutDate,Instant firstSubmittedAt) {
    private void requireOwnerAndCheckOut(long caller){
        if(caller!=customerId)throw new ReviewException(403,"REVIEW_FORBIDDEN","Only the reservation customer may review it.");
        if(!"CHECKED_OUT".equals(reservationStatus))throw new ReviewException(409,"REVIEW_NOT_CHECKED_OUT","The reservation must be checked out.");
    }
    public void requireCreate(long caller,LocalDate branchToday){
        requireOwnerAndCheckOut(caller);
        if(firstSubmittedAt!=null)throw new ReviewException(409,"REVIEW_ALREADY_EXISTS","Each reservation may have only one review.");
        if(checkOutDate==null||branchToday==null||branchToday.isBefore(checkOutDate)||branchToday.isAfter(checkOutDate.plusDays(30)))
            throw new ReviewException(409,"REVIEW_CREATE_WINDOW_CLOSED","Reviews may be submitted within 30 days after check-out.");
    }
    public void requireEdit(long caller,Instant databaseNow){
        requireOwnerAndCheckOut(caller);
        if(firstSubmittedAt==null)throw new ReviewException(404,"REVIEW_NOT_FOUND","Review not found.");
        if(databaseNow==null||databaseNow.isBefore(firstSubmittedAt)||databaseNow.isAfter(firstSubmittedAt.plus(7,ChronoUnit.DAYS)))
            throw new ReviewException(409,"REVIEW_EDIT_WINDOW_CLOSED","Reviews may be edited within 7 days of the original submission.");
    }
}
