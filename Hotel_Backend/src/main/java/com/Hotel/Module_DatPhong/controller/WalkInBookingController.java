package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.service.*;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reception/walk-in")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class WalkInBookingController {
    private final CustomerService customers;private final WalkInBookingService bookings;
    public WalkInBookingController(CustomerService customers,WalkInBookingService bookings){this.customers=customers;this.bookings=bookings;}
    private Session session(Authentication a){return a.getDetails() instanceof Session s?s:null;}
    public record Confirmation(WalkInBooking.Request request,String quoteToken){}
    @GetMapping("/customers") public List<WalkInBooking.Customer> customers(Authentication a,@RequestParam(required=false)String phone,@RequestParam(required=false)String email){
        return customers.findByPhoneOrEmail(a.getName(),session(a),phone,email);
    }
    @PostMapping("/preview") public BookingPlacement.Quote preview(Authentication a,@RequestBody WalkInBooking.Request request){return bookings.preview(a.getName(),session(a),request);}
    @PostMapping("/confirm") @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public WalkInBooking.Receipt confirm(Authentication a,@RequestHeader("Idempotency-Key")UUID key,@RequestBody Confirmation body,jakarta.servlet.http.HttpServletRequest http){
        return bookings.confirm(a.getName(),session(a),body.request(),key,body.quoteToken(),http.getRemoteAddr());
    }
    @ExceptionHandler(com.Hotel.Module_Payment.entity.PaymentException.class)
    public org.springframework.http.ResponseEntity<?> payment(com.Hotel.Module_Payment.entity.PaymentException ex){
        return org.springframework.http.ResponseEntity.status(ex.status()).body(Map.of("code",ex.code(),"message",ex.getMessage()));
    }
}
