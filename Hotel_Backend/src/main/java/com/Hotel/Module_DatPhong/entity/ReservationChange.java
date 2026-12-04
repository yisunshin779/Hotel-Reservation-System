package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ReservationChange {
    private ReservationChange() {}
    public record Item(long roomTypeId,int quantity) {}
    public record Target(LocalDate checkIn,LocalDate checkOut,int guestCount,List<Item> items) {}
    public record Night(LocalDate date,BigDecimal price) {}
    public record Room(long roomTypeId,int quantity,BigDecimal subtotal,List<Night> nights,CancellationPolicy cancellationPolicy) {}
    public record Quote(String code,long version,Target target,List<Room> rooms,BigDecimal subtotal,BigDecimal discount,
            BigDecimal total,BigDecimal priceDifference,BigDecimal balanceDue,BigDecimal refundNew,String quoteToken) {}
    public record Result(long changeId,String code,long version,String status,Instant holdExpiresAt,Quote quote,
            List<ReservationCancellation.Refund> refunds) {}
    public record Balance(BigDecimal discount,BigDecimal total,BigDecimal balanceDue,BigDecimal refundNew) {}
    /** Preserve the booked amount, capped by the new room price; pending refunds are already committed. */
    public static Balance balance(BigDecimal subtotal,BigDecimal originalDiscount,BigDecimal paid,BigDecimal allocatedRefunds) {
        if(subtotal.signum()<0 || originalDiscount.signum()<0 || paid.signum()<0 || allocatedRefunds.signum()<0
                || allocatedRefunds.compareTo(paid)>0)throw new IllegalArgumentException("Số tiền của đơn không hợp lệ.");
        var discount=originalDiscount.min(subtotal);
        var total=subtotal.subtract(discount);
        var availablePaid=paid.subtract(allocatedRefunds);
        return new Balance(discount,total,total.subtract(availablePaid).max(BigDecimal.ZERO),availablePaid.subtract(total).max(BigDecimal.ZERO));
    }
}
