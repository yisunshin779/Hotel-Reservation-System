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
import com.Hotel.Module_TaiKhoan.dto.ChangePasswordRequestDTO;
import com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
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

    @PutMapping("/me/password")
    public ResponseEntity<?> changeMyPassword(Authentication authentication,
                                              @Valid @RequestBody ChangePasswordRequestDTO request) {
        if (!(authentication.getDetails() instanceof JwtTokenProvider.Session session)) {
            throw new AccountAccessDeniedException("SESSION_REVOKED", "Phiên đăng nhập không hợp lệ. Vui lòng đăng nhập lại.");
        }
        authService.changePassword(session, request);
        return ResponseEntity.ok(Map.of("status", "success",
                "message", "Đã đổi mật khẩu. Vui lòng đăng nhập lại bằng mật khẩu mới."));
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
