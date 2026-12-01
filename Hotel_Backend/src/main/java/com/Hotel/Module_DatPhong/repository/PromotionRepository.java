package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.PromotionQuote;
import java.util.Optional;

public interface PromotionRepository {
    java.time.LocalDate today(long branch);
    Optional<PromotionQuote.Policy> find(String code,long customer,boolean lock);
}
