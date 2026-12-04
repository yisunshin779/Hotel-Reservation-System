package com.Hotel.Module_ChiNhanh.repository;

import com.Hotel.Module_ChiNhanh.entity.Branch;
import java.time.LocalTime;
import java.util.List;

public interface BranchRepository {
    record Information(String name,String address,String city,String phone,LocalTime checkinTime,LocalTime checkoutTime) {}
    List<Branch> list();
    Branch find(long id,boolean lock);
    Branch create(Information information,long actor);
    Branch update(Branch before,Information information,long actor);
    /** total counts every blocking reservation; listed holds the first rows (by check_in, id), both from one statement. */
    record BlockingReservations(long total,List<com.Hotel.Module_ChiNhanh.entity.BranchDeactivationBlockedException.BlockingReservation> listed) {}
    /** D-2026-12-02-03: CHECKED_IN, or CONFIRMED / live PENDING_PAYMENT arriving from today (branch time zone). */
    BlockingReservations reservationsBlockingDeactivation(long branchId,int limit);
    Branch deactivate(Branch before,long actor);
}
