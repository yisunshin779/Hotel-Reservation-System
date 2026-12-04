package com.Hotel.Module_GiaPhong.entity;

import java.math.BigDecimal;
import java.time.LocalDate;

public record PriceRuleData(String name,LocalDate startsOn,LocalDate endsOn,BigDecimal nightlyPrice,Integer priority) {}
