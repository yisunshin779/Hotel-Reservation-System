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
    boolean hasReservationsBlockingDeactivation(long branchId);
    Branch deactivate(Branch before,long actor);
}
