package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Cancellation outcome is frozen; refund execution status can progress separately. */
public record ReservationCancellation(long reservationId, String code, UUID requestId, String reason,
        BigDecimal fee, BigDecimal retained, BigDecimal refundTotal, Instant cancelledAt, List<Refund> refunds) {
    public record Refund(long id, long paymentId, String method, BigDecimal amount, String status) {}
    public record CashTask(long refundId,long reservationId,String code,BigDecimal amount,Instant requestedAt) {}
    public record CashPage(List<CashTask> items,int page,int pageSize,long total) {}
}
