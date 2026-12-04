package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.ArrivalDeadline;
import java.time.Instant;

public interface ArrivalDeadlineRepository {
    record Context(long id,long branchId,String status,Instant deadline,Instant checkout,long version) {}
    Context find(long reservation,boolean lock);
    Instant now();
    ArrivalDeadline save(Context before,Instant deadline,long actor,String reason);
}
