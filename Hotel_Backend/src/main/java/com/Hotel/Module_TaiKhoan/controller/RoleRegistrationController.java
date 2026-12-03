package com.Hotel.Module_TaiKhoan.controller;

import java.util.Map;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.Hotel.Module_TaiKhoan.security.AccountSessions;
import com.Hotel.Module_TaiKhoan.service.RoleRegistrationService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
public class RoleRegistrationController {
    private final RoleRegistrationService service;
    public RoleRegistrationController(RoleRegistrationService service) { this.service=service; }
    @GetMapping("/api/v1/auth/registration-options")
    public Object options() { return Map.of("data",service.branches()); }
    @GetMapping("/api/v1/admin/role-requests")
    @PreAuthorize("hasRole('ADMIN')")
    public Object requests() { return Map.of("data",service.requests()); }
    public record Review(@NotNull Boolean approve, @Size(max=500) String note) {}
    @PostMapping("/api/v1/admin/role-requests/{id}/review")
    @PreAuthorize("hasRole('ADMIN')")
    public Object review(@PathVariable UUID id, @Valid @RequestBody Review request, Authentication auth) {
        service.review(id,request.approve(),request.note(),AccountSessions.current(auth));
        return Map.of("status","success","message",request.approve()?"Đã duyệt cấp quyền. Tài khoản có thể đăng nhập.":"Đã từ chối yêu cầu.");
    }
}
