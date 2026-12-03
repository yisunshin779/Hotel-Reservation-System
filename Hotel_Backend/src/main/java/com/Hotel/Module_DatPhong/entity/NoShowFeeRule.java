package com.Hotel.Module_DatPhong.entity;

/**
 * RoomType.noShowFeeRule (UC20 class diagram) as decided in D-2026-12-03-01: the first {@code feeNights}
 * booked nights. {@code configured=false} means no rule, so the report's default of one first night applies.
 * Independent of {@link CancellationPolicy}.
 */
public record NoShowFeeRule(long roomTypeId,int feeNights,boolean configured) {}
