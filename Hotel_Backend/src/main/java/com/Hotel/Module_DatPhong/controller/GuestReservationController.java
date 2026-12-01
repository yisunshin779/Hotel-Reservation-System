package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.ReservationView;
import com.Hotel.Module_DatPhong.service.GuestReservationService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.time.LocalDate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/bookings/mine")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class GuestReservationController {
    private final GuestReservationService service;
    public GuestReservationController(GuestReservationService service){this.service=service;}
    private JwtTokenProvider.Session session(Authentication authentication){
        return authentication!=null && authentication.getDetails() instanceof JwtTokenProvider.Session session?session:null;
    }
    @GetMapping
    public ReservationView.Page history(Authentication authentication,@RequestParam(required=false)String status,
            @RequestParam(required=false)@DateTimeFormat(iso=DateTimeFormat.ISO.DATE)LocalDate from,
            @RequestParam(required=false)@DateTimeFormat(iso=DateTimeFormat.ISO.DATE)LocalDate to,
            @RequestParam(required=false)String keyword,@RequestParam(defaultValue="1")int page){
        return service.history(session(authentication),status,from,to,keyword,page);
    }
    @GetMapping("/{code}")
    public ReservationView.Detail detail(Authentication authentication,@PathVariable String code){return service.detail(session(authentication),code);}
}
