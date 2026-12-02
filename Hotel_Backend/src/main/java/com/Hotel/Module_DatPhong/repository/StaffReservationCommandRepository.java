package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.ReservationNotes;
import com.Hotel.Module_DatPhong.entity.ReservationGuestContact;

public interface StaffReservationCommandRepository {
    ReservationNotes lockWithinScope(String code,Long branch);
    ReservationNotes updateNotes(ReservationNotes before,String notes,long actor,String ip);
    ReservationGuestContact lockGuestContactWithinScope(String code,Long branch);
    ReservationGuestContact updateGuestContact(ReservationGuestContact before,String name,String email,String phone,long actor,String ip);
}
