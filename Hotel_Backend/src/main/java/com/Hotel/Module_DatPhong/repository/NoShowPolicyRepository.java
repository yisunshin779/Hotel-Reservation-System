package com.Hotel.Module_DatPhong.repository;

import java.util.Optional;

public interface NoShowPolicyRepository {
    /** Same advisory lock as booking, so a change and the snapshot taken by a new reservation are serialized. */
    void lockRoomType(long roomType);
    Optional<Integer> feeNights(long roomType);
    void save(long roomType,int feeNights,long actor);
    boolean remove(long roomType,long actor);
}
