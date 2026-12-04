package com.Hotel.Module_DanhGia.repository;

import com.Hotel.Module_DanhGia.entity.Review;
import com.Hotel.Module_DanhGia.entity.ReviewDraft;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ReviewRepository {
    record Reservation(long id,String code,long customerId,String status,LocalDate checkOutDate,LocalDate branchToday) {}
    Reservation reservation(String code,boolean lock);
    List<Long> purchasedRoomTypes(long reservationId);
    Optional<Review> review(long reservationId,boolean lock);
    Review create(Reservation reservation,long roomTypeId,ReviewDraft draft,long actor,String ip);
    Review update(Reservation reservation,Review before,long roomTypeId,ReviewDraft draft,long actor,String ip);
    java.time.Instant now();
}
