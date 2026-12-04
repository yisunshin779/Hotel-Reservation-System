package com.Hotel.Module_KhuyenMai.entity;

import java.math.BigDecimal;
import java.util.Set;

public record PromotionCondition(BigDecimal minOrder,Integer minNights,Set<Long> roomTypeIds,String customerScope) {}
