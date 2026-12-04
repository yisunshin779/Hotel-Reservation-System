package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** An availability quote does not reserve inventory or change the domain state. */
public record RoomOffer(long roomTypeId,String name,int available,BigDecimal basePrice,int capacity,
        int quantity,int nights,BigDecimal total,List<NightPrice> prices,long branchId,String branchName) {
    public record NightPrice(LocalDate date,BigDecimal price) {}
}
