package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

public interface ReservationChangeRepository {
    record Context(long id,String code,long version,long branchId,String status,Instant holdExpiresAt,
            LocalDate localToday,BigDecimal originalDiscount,BigDecimal total,BigDecimal paid,BigDecimal allocatedRefunds) {}
    record Replay(String requestHash,ReservationChange.Result result) {}
    Context owned(long customer,String code,boolean lock);
    Context scoped(Long branch,String code,boolean lock);
    Optional<Replay> replay(long reservation,UUID request);
    void lockTypes(long reservation,List<ReservationChange.Item> items);
    List<ReservationChange.Room> quoteRooms(Context context,ReservationChange.Target target);
    ReservationChange.Result apply(Context context,ReservationChange.Quote quote,UUID request,String hash,long actor,
            String status,String auditAction,String ip);
    void linkRefunds(long change,List<ReservationCancellation.Refund> refunds);
    Optional<String> changeRefundCode(long reservation,long refund);
}
