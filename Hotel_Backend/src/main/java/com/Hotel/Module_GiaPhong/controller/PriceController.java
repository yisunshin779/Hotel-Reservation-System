package com.Hotel.Module_GiaPhong.controller;

import com.Hotel.Module_GiaPhong.entity.*;
import com.Hotel.Module_GiaPhong.service.PriceManagementService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/v1/management/room-types/{roomType}/seasonal-prices")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class PriceController {
    public record Update(Long expectedVersion,PriceRuleData data){}
    public record Version(Long expectedVersion){}
    private final PriceManagementService service;
    public PriceController(PriceManagementService service){this.service=service;}
    private JwtTokenProvider.Session session(Authentication a){return a.getDetails() instanceof JwtTokenProvider.Session s?s:null;}
    @GetMapping public PriceManagementService.Overview list(@PathVariable long roomType,Authentication a){return service.overview(roomType,a.getName(),session(a));}
    @GetMapping("/calendar") public PriceManagementService.Calendar calendar(@PathVariable long roomType,@RequestParam int year,@RequestParam int month,Authentication a){return service.calendar(roomType,year,month,a.getName(),session(a));}
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public SeasonalPriceRule create(@PathVariable long roomType,@RequestBody PriceRuleData data,Authentication a,HttpServletRequest http){return service.create(roomType,data,a.getName(),session(a),http.getRemoteAddr());}
    @PutMapping("/{id}") public SeasonalPriceRule edit(@PathVariable long roomType,@PathVariable long id,@RequestBody Update body,Authentication a,HttpServletRequest http){return service.edit(roomType,id,body.expectedVersion(),body.data(),a.getName(),session(a),http.getRemoteAddr());}
    @PostMapping("/{id}/stop") public SeasonalPriceRule stop(@PathVariable long roomType,@PathVariable long id,@RequestBody Version body,Authentication a,HttpServletRequest http){return service.stop(roomType,id,body.expectedVersion(),a.getName(),session(a),http.getRemoteAddr());}
}
