package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.util.List;

/** UC20 design diagram policy boundary; inputs are the booked nightly price snapshots of each reservation line. */
public interface NoShowPolicy {
    record BookedNight(long roomTypeId,int quantity,BigDecimal unitPrice) {}
    /**
     * One reservation line. {@code feeNights} is the RoomType.noShowFeeRule copied onto the line when it was
     * booked (null: no rule, the default first night applies); {@code nights} are in stay order.
     */
    record BookedLine(long roomTypeId,Integer feeNights,List<BookedNight> nights) {}
    BigDecimal calculateFee(List<BookedLine> lines);
}
