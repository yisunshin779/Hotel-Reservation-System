package com.Hotel.Module_HoTro.controller;

import com.Hotel.Module_HoTro.entity.SupportRequest;
import com.Hotel.Module_HoTro.entity.SupportReply;
import com.Hotel.Module_HoTro.service.SupportService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class SupportController {
    private final SupportService service;
    public SupportController(SupportService service){this.service=service;}
    private Session session(Authentication a){return a!=null&&a.getDetails() instanceof Session s?s:null;}
    @PostMapping("/api/v1/bookings/mine/{code}/support") @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public SupportRequest create(Authentication a,@PathVariable String code,@RequestBody SupportRequest.Draft body,jakarta.servlet.http.HttpServletRequest http){return service.create(session(a),code,body,http.getRemoteAddr());}
    @GetMapping("/api/v1/bookings/mine/{code}/support")
    public java.util.List<SupportRequest> mine(Authentication a,@PathVariable String code){return service.mine(session(a),code);}
    @GetMapping("/api/v1/reception/support-requests")
    public SupportService.Inbox inbox(Authentication a,@RequestParam(defaultValue="0") long afterId,@RequestParam(defaultValue="50") int limit){return service.inbox(a.getName(),session(a),afterId,limit);}
    public record Reopen(String reason){}
    @GetMapping("/api/v1/reception/support-requests/updates")
    public SupportService.Updates updates(Authentication a,@RequestParam(defaultValue="0") long afterEventId,@RequestParam(defaultValue="50") int limit){return service.updates(a.getName(),session(a),afterEventId,limit);}
    @PostMapping("/api/v1/reception/support-requests/{id}/close")
    public SupportRequest close(Authentication a,@PathVariable long id,jakarta.servlet.http.HttpServletRequest http){return service.close(a.getName(),session(a),id,http.getRemoteAddr());}
    @PostMapping("/api/v1/reception/support-requests/{id}/replies") @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public SupportReply reply(Authentication a,@PathVariable long id,@RequestBody SupportReply.Draft body,jakarta.servlet.http.HttpServletRequest http){return service.reply(a.getName(),session(a),id,body,http.getRemoteAddr());}
    @GetMapping("/api/v1/reception/support-requests/{id}/replies")
    public java.util.List<SupportReply> receptionReplies(Authentication a,@PathVariable long id){return service.receptionReplies(a.getName(),session(a),id);}
    @GetMapping("/api/v1/bookings/mine/support/{id}/replies")
    public java.util.List<SupportReply> customerReplies(Authentication a,@PathVariable long id){return service.customerReplies(session(a),id);}
    @PostMapping("/api/v1/bookings/mine/support/{id}/reopen")
    public SupportRequest reopen(Authentication a,@PathVariable long id,@RequestBody Reopen body,jakarta.servlet.http.HttpServletRequest http){return service.reopen(session(a),id,body.reason(),http.getRemoteAddr());}
}
