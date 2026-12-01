package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.util.List;

/** UC20 design diagram policy boundary; inputs are booked first-night snapshots. */
public interface NoShowPolicy {
    record BookedNight(long roomTypeId,int quantity,BigDecimal unitPrice) {}
    BigDecimal calculateFee(List<BookedNight> nights);
}
