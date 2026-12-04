package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.service.GuestReviewService;
import com.Hotel.Module_TaiKhoan.security.AccountSessions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reviews")
public class GuestReviewController {
    private final GuestReviewService service;
    public GuestReviewController(GuestReviewService service) { this.service=service; }
    public record Request(@NotNull @Min(1) @Max(5) Integer rating, @Size(max=500) String comment) {}
    @GetMapping("/mine")
    public List<GuestReviewService.Review> mine(Authentication auth) { return service.mine(AccountSessions.current(auth)); }
    @GetMapping
    public List<GuestReviewService.Review> managed(Authentication auth) { return service.managed(AccountSessions.current(auth)); }
    @PostMapping("/reservations/{id}")
    public ResponseEntity<GuestReviewService.Review> create(Authentication auth,@PathVariable long id,@Valid @RequestBody Request request) {
        return ResponseEntity.status(201).body(service.create(AccountSessions.current(auth),id,request.rating(),request.comment()));
    }
}
