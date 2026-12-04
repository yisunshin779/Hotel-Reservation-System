package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.service.ReservationCancellationService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.Hotel.Module_DatPhong.entity.ReservationCancellation;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/bookings/mine/{code}")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class ReservationCancellationController {
    private final ReservationCancellationService service;
    public ReservationCancellationController(ReservationCancellationService service) { this.service=service; }
    private JwtTokenProvider.Session session(Authentication authentication){
        return authentication!=null && authentication.getDetails() instanceof JwtTokenProvider.Session s ? s : null;
    }
    @GetMapping("/cancellation-preview")
    public ReservationCancellationService.Preview preview(Authentication authentication,@PathVariable String code) {
        return service.preview(session(authentication),code);
    }
    public record Confirmation(String reason,BigDecimal expectedFee,BigDecimal expectedRefundTotal) {}
    @PostMapping("/cancel")
    public ReservationCancellation confirm(Authentication authentication,@PathVariable String code,
            @RequestHeader("Idempotency-Key")UUID key,@RequestBody Confirmation body) {
        return service.confirm(session(authentication),code,key,body.reason(),body.expectedFee(),body.expectedRefundTotal());
    }
}
