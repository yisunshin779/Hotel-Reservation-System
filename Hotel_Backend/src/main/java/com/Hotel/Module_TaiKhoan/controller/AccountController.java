package com.Hotel.Module_TaiKhoan.controller;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.Hotel.Module_TaiKhoan.dto.AccountProfileResponseDTO;
import com.Hotel.Module_TaiKhoan.dto.GoogleLoginRequestDTO;
import com.Hotel.Module_TaiKhoan.dto.UpdateProfileRequestDTO;
import com.Hotel.Module_TaiKhoan.service.AccountService;
import com.Hotel.Module_TaiKhoan.service.AuthService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final AccountService accountService;
    private final AuthService authService;

    public AccountController(AccountService accountService, AuthService authService) {
        this.accountService = accountService;
        this.authService = authService;
    }

    @PostMapping("/me/google")
    public ResponseEntity<Void> linkGoogle(Authentication authentication,
                                           @Valid @RequestBody GoogleLoginRequestDTO request) {
        authService.linkGoogle(authentication.getName(), request.getIdToken());
        return ResponseEntity.noContent().build();
    }

    private com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session session(Authentication authentication) {
        return authentication.getDetails() instanceof com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session session
                ? session : null;
    }

    @RequestMapping(value="/me/password", method={org.springframework.web.bind.annotation.RequestMethod.POST,org.springframework.web.bind.annotation.RequestMethod.PUT})
    public ResponseEntity<?> changePassword(Authentication authentication,
            @Valid @RequestBody com.Hotel.Module_TaiKhoan.dto.ChangePasswordRequestDTO request) {
        return ResponseEntity.ok(Map.of("status","success","data",authService.changePassword(session(authentication),request)));
    }

    @PostMapping("/me/email")
    public ResponseEntity<?> changeEmail(Authentication authentication,
            @Valid @RequestBody com.Hotel.Module_TaiKhoan.dto.ChangeEmailRequestDTO request) {
        authService.requestEmailChange(session(authentication),request);
        return ResponseEntity.accepted().body(Map.of("status","success","message","Vui lòng xác minh email mới."));
    }

    @GetMapping("/me")
    public ResponseEntity<?> getMyProfile(Authentication authentication) {
        String email = authentication.getName();
        AccountProfileResponseDTO profile = accountService.getCurrentProfile(email);
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "data", profile
        ));
    }

    @PutMapping("/me")
    public ResponseEntity<?> updateMyProfile(Authentication authentication,
                                             @Valid @RequestBody UpdateProfileRequestDTO request) {
        String email = authentication.getName();
        AccountProfileResponseDTO updated = accountService.updateCurrentProfile(email, request);
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "message", "Cập nhật hồ sơ thành công!",
            "data", updated
        ));
    }
}
