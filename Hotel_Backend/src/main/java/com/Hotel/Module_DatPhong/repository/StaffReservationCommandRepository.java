package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.ReservationNotes;

public interface StaffReservationCommandRepository {
    ReservationNotes lockWithinScope(String code,Long branch);
    ReservationNotes updateNotes(ReservationNotes before,String notes,long actor,String ip);
}
