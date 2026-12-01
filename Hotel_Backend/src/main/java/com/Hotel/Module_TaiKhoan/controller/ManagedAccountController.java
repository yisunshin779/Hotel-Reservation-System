package com.Hotel.Module_TaiKhoan.controller;

import com.Hotel.Module_TaiKhoan.entity.ManagedAccount;
import com.Hotel.Module_TaiKhoan.service.ManagedAccountService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/management/accounts")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class ManagedAccountController {
    private final ManagedAccountService service;
    private final com.Hotel.Module_TaiKhoan.service.StaffAccountService staff;
    public ManagedAccountController(ManagedAccountService service,com.Hotel.Module_TaiKhoan.service.StaffAccountService staff){this.service=service;this.staff=staff;}
    @PostMapping
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public com.Hotel.Module_TaiKhoan.service.StaffAccountService.Created create(Authentication a,
            @jakarta.validation.Valid @RequestBody com.Hotel.Module_TaiKhoan.dto.CreateStaffAccountRequest request){
        return staff.create(a.getName(),a.getDetails() instanceof Session s?s:null,request.draft());
    }
    @GetMapping public List<ManagedAccount> list(Authentication a,@RequestParam(required=false) String role,@RequestParam(required=false) String status,@RequestParam(required=false) Long branchId){
        return service.list(a.getName(),a.getDetails() instanceof Session s?s:null,role,status,branchId);
    }
    @PostMapping("/{id}/password-link")
    @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED)
    public void resendPasswordLink(Authentication a,@PathVariable java.util.UUID id){
        staff.resendPasswordLink(a.getName(),a.getDetails() instanceof Session s?s:null,id);
    }
}
