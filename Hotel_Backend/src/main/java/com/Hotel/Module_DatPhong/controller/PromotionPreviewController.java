package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.service.PromotionPreviewService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class PromotionPreviewController {
    private final PromotionPreviewService service;
    public PromotionPreviewController(PromotionPreviewService service){this.service=service;}
    @PostMapping("/api/v1/bookings/promotion-preview")
    public PromotionPreviewService.Result preview(Authentication auth,@RequestBody PromotionPreviewService.Request request){
        return service.preview(auth!=null && auth.getDetails() instanceof JwtTokenProvider.Session session?session:null,request);
    }
}
