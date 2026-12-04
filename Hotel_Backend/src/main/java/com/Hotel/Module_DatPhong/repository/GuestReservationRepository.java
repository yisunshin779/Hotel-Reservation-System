package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.ReservationView;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface GuestReservationRepository {
    record ReviewAction(Instant submittedAt,LocalDate branchToday){}
    java.time.Instant now();
    Optional<Long> customer(UUID account,int tokenVersion);
    ReservationView.Page history(long customer,ReservationView.Filter filter);
    ReservationView.Detail detail(long customer,String code);
    Optional<ReviewAction> reviewAction(long reservationId);
    boolean closedInvoice(long reservationId);
}
