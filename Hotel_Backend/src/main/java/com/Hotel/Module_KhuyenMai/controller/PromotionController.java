package com.Hotel.Module_KhuyenMai.controller;

import com.Hotel.Module_KhuyenMai.entity.*;
import com.Hotel.Module_KhuyenMai.service.PromotionService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/management/promotions")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class PromotionController {
    public record Update(Long expectedVersion,PromotionData data){}
    public record Status(Long expectedVersion,Promotion.Status status){}
    private final PromotionService service;
    public PromotionController(PromotionService service){this.service=service;}
    private JwtTokenProvider.Session session(Authentication a){return a.getDetails() instanceof JwtTokenProvider.Session s?s:null;}
    @GetMapping public List<Promotion> list(Authentication a){return service.list(a.getName(),session(a));}
    @GetMapping("/{id}") public Promotion get(@PathVariable long id,Authentication a){return service.get(id,a.getName(),session(a));}
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Promotion create(@RequestBody PromotionData data,Authentication a,jakarta.servlet.http.HttpServletRequest http){return service.create(data,a.getName(),session(a),http.getRemoteAddr());}
    @PutMapping("/{id}") public Promotion update(@PathVariable long id,@RequestBody Update body,Authentication a,jakarta.servlet.http.HttpServletRequest http){return service.update(id,body.expectedVersion(),body.data(),a.getName(),session(a),http.getRemoteAddr());}
    @PutMapping("/{id}/status") public Promotion status(@PathVariable long id,@RequestBody Status body,Authentication a,jakarta.servlet.http.HttpServletRequest http){return service.status(id,body.expectedVersion(),body.status(),a.getName(),session(a),http.getRemoteAddr());}
    @DeleteMapping("/{id}") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id,@RequestParam Long expectedVersion,Authentication a,jakarta.servlet.http.HttpServletRequest http){service.delete(id,expectedVersion,a.getName(),session(a),http.getRemoteAddr());}
}
