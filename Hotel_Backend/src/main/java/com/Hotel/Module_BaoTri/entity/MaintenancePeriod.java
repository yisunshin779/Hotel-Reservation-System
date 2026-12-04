package com.Hotel.Module_BaoTri.entity;

import java.time.Instant;
import java.time.LocalDate;

public record MaintenancePeriod(long id,long roomId,LocalDate startsOn,LocalDate endsOn,String reason,boolean active,
        Long createdBy,Instant createdAt,Instant startedAt,Instant closedAt,Long closedBy,String closeKind,long version) {
    public boolean effectiveOn(LocalDate day){return active&&!day.isBefore(startsOn)&&!day.isAfter(endsOn);}
}
