package com.Hotel.Module_DichVu;
import com.Hotel.Module_TaiKhoan.security.AccountSessions;
import com.Hotel.common.HistoryPage;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/amenity-bookings")
public class AmenityBookingController {
    private final AmenityBookingService service;
    public AmenityBookingController(AmenityBookingService service) { this.service=service; }
    @GetMapping("/options") public List<AmenityBookingService.Branch> options() { return service.branches(); }
    @GetMapping("/mine")
    public HistoryPage<AmenityBookingService.Entry> mine(Authentication auth,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
        @RequestParam(defaultValue="") String search,@RequestParam(defaultValue="ALL") String status) {
        return service.mine(AccountSessions.current(auth).accountId(),page,size,search,status);
    }
    @PostMapping public ResponseEntity<AmenityBookingService.Entry> create(Authentication auth,@Valid @RequestBody AmenityBookingService.Request request) {
        return ResponseEntity.status(201).body(service.create(AccountSessions.current(auth),request));
    }
    @PostMapping("/{id}/cancel") public AmenityBookingService.Entry cancel(Authentication auth,@PathVariable UUID id) {
        return service.cancel(AccountSessions.current(auth),id);
    }
    @GetMapping("/staff")
    public HistoryPage<AmenityBookingService.StaffEntry> staff(Authentication auth,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
        @RequestParam(defaultValue="ALL") String status) {
        return service.staffList(auth.getName(),AccountSessions.current(auth),page,size,status);
    }
    public record Decision(String action,String note) {}
    @PostMapping("/staff/{id}/decision")
    public AmenityBookingService.Entry decide(Authentication auth,@PathVariable UUID id,@RequestBody Decision request) {
        return service.decide(auth.getName(),AccountSessions.current(auth),id,request.action(),request.note());
    }
}
