package com.Hotel.Module_TaiKhoan.controller;
import com.Hotel.Module_DatPhong.service.BookingHistoryService;
import com.Hotel.Module_TaiKhoan.security.AccountSessions;
import com.Hotel.common.HistoryPage;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/bookings")
public class GuestHistoryController {
    private final BookingHistoryService history;
    public GuestHistoryController(BookingHistoryService history) { this.history=history; }
    @GetMapping("/history")
    public HistoryPage<BookingHistoryService.Entry> mine(Authentication authentication,
            @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size,
            @RequestParam(defaultValue="") String search, @RequestParam(defaultValue="ALL") String paymentStatus,
            @RequestParam(defaultValue="ALL") String status) {
        return history.mine(AccountSessions.current(authentication).accountId(),page,size,search,paymentStatus,status);
    }
}
