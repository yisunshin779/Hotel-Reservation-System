package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Cancellation outcome is frozen; refund execution status can progress separately. */
public record ReservationCancellation(long reservationId, String code, UUID requestId, String reason,
        BigDecimal fee, BigDecimal retained, BigDecimal refundTotal, Instant cancelledAt, List<Refund> refunds) {
    public record Refund(long id, long paymentId, String method, BigDecimal amount, String status) {}
    public record CashTask(long refundId, long reservationId, long paymentId, String code,
            long branchId, String branchName, String guestName, String guestPhone,
            String reservationStatus, String source, String reason,
            BigDecimal amount, String status, Instant requestedAt,
            Instant completedAt, String completedBy) {}
    public record CashPage(List<CashTask> items, int page, int pageSize, long total,
            long pendingCount, BigDecimal pendingAmount, long doneCount) {}
    public record CheckoutPaymentOption(long paymentId, String method, BigDecimal amount,
            BigDecimal allocatedAmount, BigDecimal availableAmount, Instant paidAt) {}
    public record CheckoutRefundItem(long refundId, long paymentId, String method, BigDecimal amount,
            String status, String reason, Instant requestedAt, Instant completedAt, String completedBy) {}
    public record CheckoutContext(long reservationId, String code, long branchId, String branchName,
            String guestName, String guestPhone, String reservationStatus,
            BigDecimal grossAmount, BigDecimal paidAmount, BigDecimal refundedAmount,
            BigDecimal pendingRefundAmount, BigDecimal surplusAmount, BigDecimal unallocatedSurplus,
            List<CheckoutPaymentOption> payments, List<CheckoutRefundItem> refunds) {}
}
