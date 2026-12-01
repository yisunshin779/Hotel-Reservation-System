package com.Hotel.Module_BaoTri.controller;

import com.Hotel.Module_BaoTri.entity.*;
import com.Hotel.Module_BaoTri.service.MaintenanceService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/maintenance")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class MaintenanceController {
    public record Create(long roomId,java.time.LocalDate startsOn,java.time.LocalDate endsOn,String reason){}
    public record Version(Long expectedVersion){}
    private final MaintenanceService service;
    public MaintenanceController(MaintenanceService service){this.service=service;}
    private JwtTokenProvider.Session session(Authentication a){return a.getDetails() instanceof JwtTokenProvider.Session s?s:null;}
    @GetMapping("/rooms/{room}") public MaintenanceService.Overview history(@PathVariable long room,Authentication a){return service.history(room,a.getName(),session(a));}
    @PostMapping("/locks") @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public MaintenancePeriod create(@RequestBody Create data,Authentication a,HttpServletRequest http){return service.create(data.roomId(),new MaintenancePlan(data.startsOn(),data.endsOn(),data.reason()),a.getName(),session(a),http.getRemoteAddr());}
    @PostMapping("/locks/{id}/close") public MaintenancePeriod close(@PathVariable long id,@RequestBody Version body,Authentication a,HttpServletRequest http){return service.closeEarly(id,body.expectedVersion(),a.getName(),session(a),http.getRemoteAddr());}
}
