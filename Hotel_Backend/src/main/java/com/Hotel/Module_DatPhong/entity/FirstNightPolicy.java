package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.util.List;

/** Default explicitly specified in OC-20.02; never reads a current room price or invents a collection. */
public final class FirstNightPolicy implements NoShowPolicy {
    public BigDecimal calculateFee(List<BookedNight> nights){
        if(nights==null || nights.isEmpty())throw new IllegalArgumentException("Thiếu snapshot đêm đầu.");
        BigDecimal fee=BigDecimal.ZERO;
        for(var night:nights){
            if(night==null || night.quantity()<=0 || night.unitPrice()==null || night.unitPrice().signum()<0)
                throw new IllegalArgumentException("Snapshot giá đêm đầu không hợp lệ.");
            fee=fee.add(night.unitPrice().multiply(BigDecimal.valueOf(night.quantity())));
        }
        return fee;
    }
}
