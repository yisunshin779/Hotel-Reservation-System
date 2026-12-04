package com.Hotel.Module_CheckInCheckOut.controller;

import com.Hotel.Module_CheckInCheckOut.entity.RoomIssue;
import com.Hotel.Module_CheckInCheckOut.service.HousekeepingService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class RoomIssueController {
    public record Report(String note){}
    private final HousekeepingService service;
    public RoomIssueController(HousekeepingService service){this.service=service;}
    private Session session(Authentication a){return a.getDetails() instanceof Session s?s:null;}
    @PostMapping("/api/v1/housekeeping/rooms/{room}/issues")
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public RoomIssue report(@PathVariable long room,@RequestBody Report body,Authentication a,HttpServletRequest http){
        return service.reportIssue(room,body.note(),a.getName(),session(a),http.getRemoteAddr());
    }
    @GetMapping("/api/v1/reception/room-issues")
    public HousekeepingService.IssuePage issues(@RequestParam(defaultValue="0") long afterId,
            @RequestParam(defaultValue="50") int limit,Authentication a){return service.issues(a.getName(),session(a),afterId,limit);}
}
