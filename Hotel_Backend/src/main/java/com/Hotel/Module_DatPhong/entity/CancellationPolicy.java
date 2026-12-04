package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;

/** Values are explicit configuration, never an inferred fee from a deposit or no-show. */
public record CancellationPolicy(int freeBeforeHours,BigDecimal lateFeePercent) {}
