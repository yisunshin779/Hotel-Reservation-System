package com.Hotel.Module_NhatKy.controller;

import com.Hotel.Module_NhatKy.entity.*;
import com.Hotel.Module_NhatKy.service.AuditLogService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.time.Instant;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/management/audit-logs")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class AuditLogController {
    private final AuditLogService service;
    public AuditLogController(AuditLogService service){this.service=service;}
    private JwtTokenProvider.Session session(Authentication a){return a.getDetails() instanceof JwtTokenProvider.Session s?s:null;}
    @GetMapping public AuditLogService.Page list(@RequestParam Instant from,@RequestParam Instant to,
            @RequestParam(required=false)String actorId,@RequestParam(required=false)String action,@RequestParam(required=false)String entity,
            @RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="50")int limit,Authentication auth){
        return service.list(new LogFilter(from,to,actorId,action,entity),page,limit,auth.getName(),session(auth));
    }
    @GetMapping("/{id}") public AuditLog detail(@PathVariable String id,Authentication auth){return service.detail(id,auth.getName(),session(auth));}
    @GetMapping("/export") public ResponseEntity<byte[]> export(@RequestParam Instant from,@RequestParam Instant to,
            @RequestParam(required=false)String actorId,@RequestParam(required=false)String action,@RequestParam(required=false)String entity,Authentication auth){
        var body=service.export(new LogFilter(from,to,actorId,action,entity),auth.getName(),session(auth));
        return ResponseEntity.ok().header("Content-Type","text/csv; charset=UTF-8")
            .header("Content-Disposition","attachment; filename=\"audit-logs.csv\"").body(body);
    }
}
