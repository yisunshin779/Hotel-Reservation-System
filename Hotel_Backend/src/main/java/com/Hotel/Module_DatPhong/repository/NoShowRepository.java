package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.ReservationCancellation;
import java.math.BigDecimal;
import java.util.*;

public interface NoShowRepository {
    record Candidate(long id,String code,List<com.Hotel.Module_DatPhong.entity.NoShowPolicy.BookedNight> firstNight,BigDecimal paid,BigDecimal allocatedRefunds) {}
    record Outcome(String code,BigDecimal retained,BigDecimal refundTotal) {}
    Optional<Outcome> outcome(long reservation);
    boolean ownsRefund(long reservation,long refund);
    List<Long> due();
    Optional<Candidate> lockDue(long id);
    void mark(Candidate candidate,BigDecimal fee,BigDecimal retained,BigDecimal refundTotal);
    void link(long reservation,List<ReservationCancellation.Refund> refunds);
}
