package com.Hotel.Module_CheckInCheckOut.repository;

import com.Hotel.Module_CheckInCheckOut.entity.ServiceUsage;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public interface ServiceUsageRepository {
    record Offering(long id, String name, String category, String unit, BigDecimal price) {}
    List<Offering> catalogue(long branch);
    Offering lockOffering(long branch, long service);
    List<ServiceUsage> list(long reservation);
    ServiceUsage usage(long reservation, long usage);
    long add(long reservation, long service, int quantity, BigDecimal price, Instant usedAt, String note, long actor);
    void edit(long usage, int quantity, Instant usedAt, String note);
    void voidUsage(long usage, String reason, Instant now);
    void audit(long actor, long usage, String action, String reason, ServiceUsage before, ServiceUsage after);
}
