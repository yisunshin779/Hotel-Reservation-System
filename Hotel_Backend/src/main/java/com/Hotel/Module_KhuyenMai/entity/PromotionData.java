package com.Hotel.Module_KhuyenMai.entity;

import java.math.BigDecimal;
import java.time.Instant;

public record PromotionData(String code,String name,DiscountType kind,BigDecimal amount,BigDecimal maxDiscount,
        Instant startsAt,Instant endsAt,Integer maxUses,Integer perCustomerLimit,PromotionCondition condition) {
    public enum DiscountType { PERCENT, FIXED }
}
