package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.time.*;
import java.util.*;

public interface SharedBookingRepository {
    LocalDate today(long branch);
    Instant now();
    void lockTypes(List<BookingPlacement.Item> items);
    Optional<PromotionQuote.Policy> promotion(String code,long customer,boolean lock);
    CancellationPolicy policy(long roomType);
    BookingPlacement.Receipt create(long customer,BookingPlacement.Request request,BookingPlacement.Quote quote,String channel,boolean confirmed);
}