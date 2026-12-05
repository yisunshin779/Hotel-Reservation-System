package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.CancellationQuote;
import com.Hotel.Module_DatPhong.entity.ReservationCancellation;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CancellationRepository {
    record Context(long id, String code, String status, Instant checkinAt, BigDecimal total,
            BigDecimal paid, BigDecimal refunded, BigDecimal pending, List<CancellationQuote.Line> lines) {}
    Context owned(long customer, String code);
    Context lockOwned(long customer, String code);
    Context scoped(Long branch,String code,boolean lock);
    long lockCustomer(UUID account, int version);
    long customerActor(long customer);
    record Payment(long id, String method, BigDecimal available) {}
    List<Payment> refundablePayments(long reservation);
    Optional<ReservationCancellation> cancellation(long reservation);
    ReservationCancellation cancel(Context context, UUID request, String reason, CancellationQuote quote, long actor);
    record StaffRequest(long actor,boolean waiveFee,String waiverReason,BigDecimal policyFee,String ip){}
    Optional<StaffRequest> staffRequest(long reservation);
    ReservationCancellation cancelStaff(Context context,UUID request,String reason,CancellationQuote quote,StaffRequest staff);
    void notice(long reservation, String key, String subject, String message);
    ReservationCancellation.CashPage cashQueue(Long branchId, String statusFilter, String search, int page);
    Optional<Long> findReservationIdByCode(String code);
    record ReservationMeta(String branchName, String guestName, String guestPhone) {}
    ReservationMeta reservationMeta(long reservationId);
    List<ReservationCancellation.CheckoutPaymentOption> checkoutPayments(long reservationId);
    List<ReservationCancellation.CheckoutRefundItem> checkoutRefunds(long reservationId);
    Instant now();
}
