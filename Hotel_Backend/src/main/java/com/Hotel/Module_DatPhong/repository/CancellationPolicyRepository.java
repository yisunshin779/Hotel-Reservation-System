package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.CancellationPolicy;
import java.util.Optional;
import java.util.UUID;

public interface CancellationPolicyRepository {
    void lockRoomType(long roomType);
    Optional<CancellationPolicy> policy(long roomType);
    void save(long roomType,CancellationPolicy policy,long actor);
}
