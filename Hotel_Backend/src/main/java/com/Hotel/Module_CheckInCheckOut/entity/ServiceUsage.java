package com.Hotel.Module_CheckInCheckOut.entity;

import java.math.BigDecimal;
import java.time.Instant;

/** UC18: the service price is a snapshot, independent of future catalogue changes. */
public record ServiceUsage(long id, long reservationId, long serviceId, String serviceName,
        int quantity, BigDecimal unitPrice, Instant usedAt, String note, Instant voidedAt, String voidReason) {
    public BigDecimal total() { return unitPrice.multiply(BigDecimal.valueOf(quantity)); }
}
