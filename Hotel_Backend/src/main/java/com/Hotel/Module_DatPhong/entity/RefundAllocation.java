package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;

/** An amount reserved against one actually collected payment, using its original method. */
public record RefundAllocation(long paymentId,String method,BigDecimal amount) {}
