package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.ReservationCancellation;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

public interface NoShowRepository {
    record Candidate(long id,String code,List<com.Hotel.Module_DatPhong.entity.NoShowPolicy.BookedLine> lines,BigDecimal paid,BigDecimal allocatedRefunds) {}
    record Outcome(String code,BigDecimal retained,BigDecimal refundTotal) {}
    record RestoreCandidate(long id,String code,long branchId,String status,LocalDate today,LocalDate checkout,long version,
        boolean hasOutcome,BigDecimal fee,BigDecimal retained,BigDecimal refundTotal) {}
    record InventoryNight(long roomTypeId,LocalDate date,int quantity) {}
    Optional<Outcome> outcome(long reservation);
    boolean ownsRefund(long reservation,long refund);
    List<Long> due();
    Optional<Candidate> lockDue(long id);
    void mark(Candidate candidate,BigDecimal fee,BigDecimal retained,BigDecimal refundTotal,String feeBasis);
    void link(long reservation,List<ReservationCancellation.Refund> refunds);
    RestoreCandidate lockForRestore(String code,long branchId);
    List<Long> roomTypes(long reservation);
    void lockTypes(List<Long> types);
    LocalDate today(long branch);
    List<InventoryNight> remainingNights(long reservation,LocalDate today);
    boolean roomTypeActive(long roomType);
    int available(long roomType,LocalDate date);
    com.Hotel.Module_DatPhong.entity.NoShowRestoration restore(RestoreCandidate candidate,long actor,String reason);
}
