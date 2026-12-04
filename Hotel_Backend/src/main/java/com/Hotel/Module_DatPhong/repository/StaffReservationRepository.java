package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.StaffReservationView;

public interface StaffReservationRepository {
    java.time.Instant now();
    StaffReservationView.Page search(Long allowedBranch,StaffReservationView.Filter filter);
    StaffReservationView.Detail detail(Long allowedBranch,String code);
}
