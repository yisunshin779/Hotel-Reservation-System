package com.Hotel.Module_ChiNhanh.entity;

import java.time.LocalTime;

public record Branch(long id,String name,String address,String city,String phone,LocalTime checkinTime,
        LocalTime checkoutTime,String timezone,boolean active,long roomCount,long version) {}
