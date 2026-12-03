package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.util.List;

/**
 * OC-20.02 "phí no-show theo chính sách áp dụng của RoomType" under decision D-2026-12-03-01: each line is
 * charged its first N booked nights, N being the rule snapshotted on the line; lines are added together.
 * A line without a rule falls back to {@link FirstNightPolicy}, the default fixed by the report.
 */
public final class RoomTypeNoShowPolicy implements NoShowPolicy {
    private final FirstNightPolicy fallback=new FirstNightPolicy();
    public BigDecimal calculateFee(List<BookedLine> lines){
        if(lines==null || lines.isEmpty())throw new IllegalArgumentException("Thiếu snapshot đêm đầu.");
        BigDecimal fee=BigDecimal.ZERO;
        for(var line:lines){
            if(line==null || line.nights()==null || line.nights().isEmpty())throw new IllegalArgumentException("Thiếu snapshot đêm đầu.");
            if(line.feeNights()==null){fee=fee.add(fallback.calculateFee(List.of(line)));continue;}
            if(line.feeNights()<1)throw new IllegalArgumentException("Số đêm tính phí no-show không hợp lệ.");
            int charged=Math.min(line.feeNights(),line.nights().size());
            for(int i=0;i<charged;i++)fee=fee.add(FirstNightPolicy.charge(line.nights().get(i)));
        }
        return fee;
    }
    /** Nights actually charged for a line: the rule capped at the booked stay, or 1 by default. */
    public static int chargedNights(BookedLine line){
        return line.feeNights()==null?1:Math.min(line.feeNights(),line.nights().size());
    }
}
