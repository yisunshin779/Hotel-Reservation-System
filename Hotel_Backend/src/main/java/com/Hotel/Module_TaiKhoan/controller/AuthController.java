package com.Hotel.Module_TaiKhoan.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.Hotel.Module_TaiKhoan.dto.AuthResponseDTO;
import com.Hotel.Module_TaiKhoan.dto.ForgotPasswordRequestDTO;
import com.Hotel.Module_TaiKhoan.dto.GoogleLoginRequestDTO;
import com.Hotel.Module_TaiKhoan.dto.LoginRequestDTO;
import com.Hotel.Module_TaiKhoan.dto.RegistrationRequestDTO;
import com.Hotel.Module_TaiKhoan.dto.ResetPasswordRequestDTO;
import com.Hotel.Module_TaiKhoan.service.AuthService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final com.Hotel.Module_TaiKhoan.service.AuditedLoginService logins;

    /** OC-03.01: identical for existing, unknown and ineligible e-mails. */
    public static final String FORGOT_PASSWORD_MESSAGE =
        "Nếu email thuộc một tài khoản đang hoạt động, hướng dẫn đặt lại mật khẩu sẽ được gửi tới email này.";

    // Constructor Injection
    public AuthController(AuthService authService, com.Hotel.Module_TaiKhoan.service.AuditedLoginService logins) {
        this.authService = authService;
        this.logins=logins;
    }

    @PostMapping("/register")
    public ResponseEntity<?> registerUser(@Valid @RequestBody RegistrationRequestDTO request) {
        
        // Gọi Service để xử lý logic băm mật khẩu và lưu DB
        authService.registerUser(request);
        
        // Trả về mã HTTP 201 (Created) cùng phản hồi dạng JSON chuẩn
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of(
                    "status", "success",
                    "message", "GUEST".equals(request.getRole())
                        ? "Đăng ký thành công! Vui lòng xác thực email trước khi đăng nhập."
                        : "Đã gửi yêu cầu đăng ký vai trò. Vui lòng xác thực email; sau đó chờ Admin duyệt cấp quyền."
                ));
    }

    @PostMapping("/login")
    public ResponseEntity<?> loginUser(@Valid @RequestBody LoginRequestDTO request, jakarta.servlet.http.HttpServletRequest http) {
        http.setAttribute(com.Hotel.Module_NhatKy.security.SecurityAuditFilter.LOGIN_HANDLED,true);
    
    // Gọi Service xử lý logic và nhận hộp DTO chứa Token
        AuthResponseDTO response = logins.local(request,http.getRemoteAddr());
    
    // Trả Token về cho React
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "message", "Đăng nhập thành công!",
            "data", response
        ));
    }

    @GetMapping("/verify")
    public ResponseEntity<?> verifyEmail(@RequestParam("token") String token) {
        // Gọi Service rà soát và đối chiếu token
        var profile = authService.verifyEmailToken(token);

        // bookingProfile: READY, PENDING_REVIEW (cần hỗ trợ liên kết hồ sơ trước khi đặt phòng) hoặc NOT_REQUIRED.
        return ResponseEntity.ok(java.util.Map.of(
            "status", "success",
            "message", profile == com.Hotel.Module_TaiKhoan.service.HotelCustomerProvisioning.Result.APPROVAL_PENDING
                ? "Email đã xác thực. Yêu cầu đăng ký vai trò đang chờ Admin phê duyệt."
                : "Tài khoản đã được xác thực thành công. Bạn có thể đăng nhập.",
            "bookingProfile", profile.bookingProfile()
        ));
    }

    @GetMapping("/verify-email-change")
    public ResponseEntity<?> verifyEmailChange(@RequestParam String token) {
        authService.verifyEmailChange(token);
        return ResponseEntity.ok(Map.of("status","success","message","Email đã được cập nhật. Vui lòng đăng nhập lại."));
    }

    @PostMapping("/resend-verification")
    public ResponseEntity<?> resendVerification(@Valid @RequestBody ForgotPasswordRequestDTO request) {
        authService.resendVerification(request.getEmail());
        return ResponseEntity.ok(Map.of("status", "success", "message",
                "Nếu tài khoản đang chờ xác thực, liên kết xác thực mới sẽ được gửi tới email này."));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@Valid @RequestBody ForgotPasswordRequestDTO request) {
        authService.forgotPassword(request.getEmail());
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "message", FORGOT_PASSWORD_MESSAGE
        ));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPassword(@Valid @RequestBody ResetPasswordRequestDTO request) {
        authService.resetPassword(request);
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "message", "Đặt lại mật khẩu thành công. Bạn có thể đăng nhập bằng mật khẩu mới."
        ));
    }

    @PostMapping("/google")
    public ResponseEntity<?> loginWithGoogle(@Valid @RequestBody GoogleLoginRequestDTO request, jakarta.servlet.http.HttpServletRequest http) {
        http.setAttribute(com.Hotel.Module_NhatKy.security.SecurityAuditFilter.LOGIN_HANDLED,true);
        AuthResponseDTO response = logins.google(request.getIdToken(),http.getRemoteAddr());
        return ResponseEntity.ok(Map.of(
            "status", "success",
            "message", "Đăng nhập bằng Google thành công!",
            "data", response
        ));
    }
}
