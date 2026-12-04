package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.util.List;

/** Default explicitly specified in OC-20.02; never reads a current room price or invents a collection. */
public final class FirstNightPolicy implements NoShowPolicy {
    public BigDecimal calculateFee(List<BookedLine> lines){
        if(lines==null || lines.isEmpty())throw new IllegalArgumentException("Thiếu snapshot đêm đầu.");
        BigDecimal fee=BigDecimal.ZERO;
        for(var line:lines){
            if(line==null || line.nights()==null || line.nights().isEmpty())throw new IllegalArgumentException("Thiếu snapshot đêm đầu.");
            fee=fee.add(charge(line.nights().get(0)));
        }
        return fee;
    }
    static BigDecimal charge(BookedNight night){
        if(night==null || night.quantity()<=0 || night.unitPrice()==null || night.unitPrice().signum()<0)
            throw new IllegalArgumentException("Snapshot giá đêm đầu không hợp lệ.");
        return night.unitPrice().multiply(BigDecimal.valueOf(night.quantity()));
    }
}
