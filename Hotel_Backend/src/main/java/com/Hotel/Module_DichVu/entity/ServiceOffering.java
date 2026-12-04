package com.Hotel.Module_DichVu.entity;

import java.math.BigDecimal;

public record ServiceOffering(long id,long branchId,String name,String category,String serviceGroup,String unit,BigDecimal price,boolean active,long version) {}
