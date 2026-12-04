package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record ReservationView(long reservationId,String code,long branchId,String branchName,
        LocalDate checkIn,LocalDate checkOut,String status,int guestCount,BigDecimal totalAmount,
        BigDecimal paidAmount,BigDecimal refundedAmount,Instant holdExpiresAt,Instant createdAt) {
    public record Page(List<ReservationView> items,int page,int pageSize,long total) {}
    public record Filter(String status,LocalDate from,LocalDate to,String keyword,int page) {}
    public record Guest(String fullName,String email,String phone,String identificationInfo) {}
    public record Room(long detailId,long roomTypeId,String name,int quantity,BigDecimal subtotal,
            CancellationPolicy cancellationPolicy) {}
    public record Night(long detailId,LocalDate date,int quantity,BigDecimal price) {}
    public record Payment(long id,String method,String status,BigDecimal amount,Instant paidAt,String obligationKey) {}
    public record Refund(long id,long paymentId,BigDecimal amount,String status,String reason) {}
    public record Service(long id,String name,int quantity,BigDecimal unitPrice,Instant usedAt,String note,Instant voidedAt) {}
    public record Assignment(long roomId,String roomNumber,Instant assignedAt,Instant releasedAt) {}
    public record Detail(ReservationView reservation,Guest guest,String specialRequests,List<Room> rooms,
            List<Night> nights,List<Payment> payments,List<Refund> refunds,List<Service> services,
            List<Assignment> assignments,List<String> actions) {}
}
