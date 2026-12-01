package com.Hotel.Module_BaoTri.repository;

import com.Hotel.Module_BaoTri.entity.*;
import java.time.LocalDate;
import java.util.List;

public interface MaintenanceRepository {
    MaintenanceRoom room(long id,boolean lock);
    List<MaintenancePeriod> history(long room);
    MaintenancePeriod period(long id,boolean lock);
    void lockDemand(long type,MaintenancePlan plan);
    void lockType(long type);
    List<MaintenanceBooking> occupants(long room,MaintenancePlan plan);
    List<MaintenancePlan.Capacity> inventory(long type,MaintenancePlan plan);
    List<MaintenanceBooking> affected(long type,List<LocalDate> dates);
    MaintenancePeriod create(MaintenanceRoom room,MaintenancePlan plan,long actor,String ip,boolean start);
    MaintenancePeriod activate(MaintenanceRoom room,MaintenancePeriod period);
    MaintenancePeriod close(MaintenanceRoom room,MaintenancePeriod period,Long actor,String ip,String kind);
    List<Long> due();
}
