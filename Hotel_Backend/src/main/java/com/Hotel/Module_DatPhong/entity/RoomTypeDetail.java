package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record RoomTypeDetail(Metadata roomType,RoomOffer quote,boolean available,CancellationPolicy cancellationPolicy,
        Reviews reviews,List<RoomOffer> suggestions) {
    public record Metadata(long id,String code,long branchId,String branchName,String name,String description,
            BigDecimal area,String bedType,int capacity,List<String> amenities,List<String> images,String view) {}
    public record Review(int score,Integer cleanliness,Integer locationScore,Integer serviceScore,Integer amenitiesScore,String content,Instant createdAt) {}
    public record Reviews(List<Review> items,int page,int pageSize,long total,BigDecimal averageScore) {}
}
