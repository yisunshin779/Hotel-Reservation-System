package com.Hotel.Module_DatPhong.config;

import com.Hotel.Module_DatPhong.entity.*;
import org.springframework.context.annotation.*;

@Configuration
public class NoShowPolicyConfiguration {
    @Bean
    NoShowPolicy noShowPolicy(){return new RoomTypeNoShowPolicy();}
}
