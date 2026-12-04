package com.Hotel.Module_DatPhong.repository;

public interface BookingHoldAuditRepository {
    void created(long customer,long reservation,java.util.UUID requestId);
}
