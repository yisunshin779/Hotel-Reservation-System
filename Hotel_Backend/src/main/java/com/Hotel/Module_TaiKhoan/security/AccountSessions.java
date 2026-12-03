package com.Hotel.Module_TaiKhoan.security;
import org.springframework.security.core.Authentication;
import com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException;
public final class AccountSessions {
    private AccountSessions() {}
    public static JwtTokenProvider.Session current(Authentication authentication) {
        if (authentication != null && authentication.getDetails() instanceof JwtTokenProvider.Session session) return session;
        throw new AccountAccessDeniedException("SESSION_REQUIRED", "Vui lòng đăng nhập để xem đơn của bạn.");
    }
}
