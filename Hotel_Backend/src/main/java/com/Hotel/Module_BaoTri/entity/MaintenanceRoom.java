package com.Hotel.Module_BaoTri.entity;

import java.time.LocalDate;
public record MaintenanceRoom(long id,long branchId,long roomTypeId,String number,boolean active,boolean branchActive,
        String occupancy,String cleaning,int version,LocalDate today) {}
