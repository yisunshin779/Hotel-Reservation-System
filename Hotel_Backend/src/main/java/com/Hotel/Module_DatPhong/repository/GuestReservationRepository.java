package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.ReservationView;
import java.util.Optional;
import java.util.UUID;

public interface GuestReservationRepository {
    java.time.Instant now();
    Optional<Long> customer(UUID account,int tokenVersion);
    ReservationView.Page history(long customer,ReservationView.Filter filter);
    ReservationView.Detail detail(long customer,String code);
}
