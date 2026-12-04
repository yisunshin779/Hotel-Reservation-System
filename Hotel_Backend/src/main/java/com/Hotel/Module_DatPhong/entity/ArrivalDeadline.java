package com.Hotel.Module_DatPhong.entity;

import java.time.Instant;

public record ArrivalDeadline(long reservationId,Instant deadline,long version) {}
