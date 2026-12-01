package com.Hotel.Module_DanhGia.entity;

import java.time.Instant;

public record Review(long id,String reservationCode,long roomTypeId,int score,Integer cleanliness,
        Integer locationScore,Integer serviceScore,Integer amenitiesScore,String content,Instant createdAt,Instant updatedAt) {}
