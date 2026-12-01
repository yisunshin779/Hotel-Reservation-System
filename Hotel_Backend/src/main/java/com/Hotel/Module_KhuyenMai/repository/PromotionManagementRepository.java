package com.Hotel.Module_KhuyenMai.repository;

import com.Hotel.Module_KhuyenMai.entity.*;
import java.util.List;
import java.util.Set;

public interface PromotionManagementRepository {
    List<Promotion> list();
    Promotion find(long id,boolean lock);
    void requireRoomTypes(Set<Long> ids);
    Promotion create(PromotionData data,long actor,String ip);
    Promotion update(Promotion before,PromotionData data,long actor,String ip);
    Promotion status(Promotion before,Promotion.Status status,long actor,String ip);
    void delete(Promotion before,long actor,String ip);
}
