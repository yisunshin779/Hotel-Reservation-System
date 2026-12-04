package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.ReservationChange;
import com.Hotel.Module_DatPhong.service.ReservationChangeService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/bookings/mine/{code}")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class ReservationChangeController {
    public record Confirmation(ReservationChange.Target target,Long expectedVersion,String quoteToken) {}
    private final ReservationChangeService service;
    public ReservationChangeController(ReservationChangeService service){this.service=service;}
    private JwtTokenProvider.Session session(Authentication auth){return auth!=null && auth.getDetails() instanceof JwtTokenProvider.Session session?session:null;}
    @PostMapping("/change-preview")
    public ReservationChange.Quote preview(@PathVariable String code,Authentication auth,@RequestBody ReservationChange.Target target){return service.preview(session(auth),code,target);}
    @PostMapping("/change")
    public ReservationChange.Result confirm(@PathVariable String code,Authentication auth,@RequestHeader("Idempotency-Key")UUID key,@RequestBody Confirmation body){
        return service.confirm(session(auth),code,key,body.target(),body.expectedVersion(),body.quoteToken());
    }
}
