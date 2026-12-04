package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.BookingPlacement;
import com.Hotel.Module_DatPhong.service.BookingPlacementService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/bookings")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class BookingPlacementController {
    public record Confirmation(BookingPlacement.Request request,String quoteToken) {}
    private final BookingPlacementService service;
    public BookingPlacementController(BookingPlacementService service){this.service=service;}
    private JwtTokenProvider.Session session(Authentication auth){return auth!=null && auth.getDetails() instanceof JwtTokenProvider.Session s?s:null;}
    @PostMapping("/preview")
    public BookingPlacement.Quote preview(Authentication auth,@RequestBody BookingPlacement.Request request){return service.preview(session(auth),request);}
    @PostMapping("/confirm")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public BookingPlacement.Receipt confirm(Authentication auth,@RequestHeader("Idempotency-Key")UUID key,@RequestBody Confirmation body){return service.confirm(session(auth),body.request(),key,body.quoteToken());}
}
