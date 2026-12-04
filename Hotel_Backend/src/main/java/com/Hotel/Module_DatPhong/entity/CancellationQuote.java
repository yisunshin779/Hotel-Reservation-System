package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** Domain calculation only. Uses booked snapshots and an explicit evaluation time. */
public record CancellationQuote(BigDecimal fee, BigDecimal retained, BigDecimal refundTotal,
        BigDecimal refunded, BigDecimal pending, BigDecimal newRefund) {
    public record Line(BigDecimal subtotal, CancellationPolicy policy) {}

    /**
     * Provisional policy interpretation recorded in the decisions document: allocate the discounted
     * room quote proportionally to booked room subtotals, apply each booked late percentage after
     * its free deadline, and round the combined fee once to two decimals. A fee can retain only
     * money actually collected; cancellation does not create a new debt for an unpaid booking.
     */
    public static CancellationQuote calculate(BigDecimal total, List<Line> lines, Instant checkin,
            Instant evaluatedAt, BigDecimal paid, BigDecimal refunded, BigDecimal pending) {
        return assess(total,lines,checkin,evaluatedAt,paid,refunded,pending,false).quote();
    }
    public record Assessment(CancellationQuote quote,BigDecimal policyFee) {}
    public static Assessment assess(BigDecimal total,List<Line> lines,Instant checkin,Instant evaluatedAt,
            BigDecimal paid,BigDecimal refunded,BigDecimal pending,boolean waiveFee){
        if (total == null || total.signum() < 0 || paid == null || paid.signum() < 0
                || refunded == null || refunded.signum() < 0 || pending == null || pending.signum() < 0
                || refunded.add(pending).compareTo(paid) > 0)
            throw new IllegalArgumentException("Số tiền đặt phòng, đã thu hoặc đã hoàn không hợp lệ.");
        if (paid.signum() == 0) return new Assessment(new CancellationQuote(zero(), zero(), zero(), zero(), zero(), zero()),zero());
        if (lines == null || lines.isEmpty() || checkin == null || evaluatedAt == null)
            throw policyRequired();
        BigDecimal base = BigDecimal.ZERO;
        BigDecimal weightedPercent = BigDecimal.ZERO;
        for (var line : lines) {
            if (line == null || line.subtotal() == null || line.subtotal().signum() < 0
                    || line.policy() == null || line.policy().freeBeforeHours() < 0
                    || line.policy().lateFeePercent() == null || line.policy().lateFeePercent().signum() < 0
                    || line.policy().lateFeePercent().compareTo(new BigDecimal("100")) > 0)
                throw policyRequired();
            base = base.add(line.subtotal());
            Instant deadline = checkin.minus(Duration.ofHours(line.policy().freeBeforeHours()));
            // At the deadline itself the guest still qualifies for the free window.
            if (evaluatedAt.isAfter(deadline))
                weightedPercent = weightedPercent.add(line.subtotal().multiply(line.policy().lateFeePercent()));
        }
        if (base.signum() == 0 && total.signum() > 0) throw policyRequired();
        var policyFee = base.signum() == 0 ? zero() : total.multiply(weightedPercent)
                .divide(base.multiply(new BigDecimal("100")), 2, RoundingMode.HALF_UP);
        var fee=waiveFee?zero():policyFee;
        var retained = fee.min(paid);
        var refundTotal = paid.subtract(retained);
        // Existing obligations are immutable. Refuse a conflicting quote before cancelling anything.
        if (refunded.add(pending).compareTo(refundTotal) > 0)
            throw new BookingReadException(409, "CANCELLATION_REFUND_CONFLICT",
                    "Khoản đã hoàn hoặc đang chờ hoàn vượt số được hoàn theo chính sách; cần đối soát trước khi hủy.");
        return new Assessment(new CancellationQuote(fee, retained, refundTotal, refunded, pending,
                refundTotal.subtract(refunded).subtract(pending)),policyFee);
    }
    private static BigDecimal zero() { return new BigDecimal("0.00"); }
    private static BookingReadException policyRequired() {
        return new BookingReadException(409, "CANCELLATION_POLICY_REQUIRED",
                "Đơn đã thu tiền cần có chính sách hủy được chốt khi đặt phòng; cần xem xét trước khi xử lý.");
    }
}
