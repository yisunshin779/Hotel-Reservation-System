package com.Hotel.Module_DanhGia.controller;

import com.Hotel.Module_DanhGia.entity.Review;
import com.Hotel.Module_DanhGia.service.ReviewService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class ReviewController {
    private final ReviewService service;
    public ReviewController(ReviewService service){this.service=service;}
    private Session session(Authentication authentication){return authentication!=null&&authentication.getDetails() instanceof Session s?s:null;}

    @GetMapping("/api/v1/bookings/mine/{code}/review")
    public Review mine(Authentication authentication,@PathVariable String code){return service.mine(session(authentication),code);}

    @PostMapping("/api/v1/bookings/mine/{code}/review") @ResponseStatus(HttpStatus.CREATED)
    public Review submit(Authentication authentication,@PathVariable String code,@RequestBody ReviewService.Write body,jakarta.servlet.http.HttpServletRequest request){
        return service.submit(session(authentication),code,body,request.getRemoteAddr());
    }

    @PutMapping("/api/v1/bookings/mine/{code}/review")
    public Review edit(Authentication authentication,@PathVariable String code,@RequestBody ReviewService.Write body,jakarta.servlet.http.HttpServletRequest request){
        return service.edit(session(authentication),code,body,request.getRemoteAddr());
    }
}
