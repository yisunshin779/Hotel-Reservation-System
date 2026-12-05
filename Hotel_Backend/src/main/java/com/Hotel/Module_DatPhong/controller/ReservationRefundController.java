package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.ReservationCancellation;
import com.Hotel.Module_DatPhong.service.ReservationRefundService;
import com.Hotel.Module_CheckInCheckOut.dto.CashRefundConfirmationDTO;
import com.Hotel.Module_CheckInCheckOut.dto.RefundResponseDTO;
import com.Hotel.Module_CheckInCheckOut.service.ReceptionistContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class ReservationRefundController {
    private final ReservationRefundService service;
    private final ReceptionistContext auth;
    public ReservationRefundController(ReservationRefundService service,ReceptionistContext auth){this.service=service;this.auth=auth;}
    @ExceptionHandler(com.Hotel.Module_CheckInCheckOut.entity.StayException.class)
    public org.springframework.http.ResponseEntity<?> stayError(com.Hotel.Module_CheckInCheckOut.entity.StayException error) {
        return org.springframework.http.ResponseEntity.status(error.status()).body(java.util.Map.of("code",error.code(),"message",error.getMessage()));
    }
    @GetMapping("/api/v1/reception/refunds")
    public ReservationCancellation.CashPage queue(
            @RequestParam(defaultValue="1") int page,
            @RequestParam(required=false) Long branchId,
            @RequestParam(defaultValue="PENDING") String status,
            @RequestParam(required=false) String q,
            HttpServletRequest request) {
        return service.queue(page, branchId, status, q, auth.refundActor(request));
    }
    @GetMapping("/api/v1/reception/refunds/checkout-context")
    public ReservationCancellation.CheckoutContext checkoutContext(
            @RequestParam String code,
            HttpServletRequest request) {
        return service.checkoutContext(code, auth.refundActor(request));
    }
    @GetMapping("/api/reservations/{id}/refunds")
    public ReservationCancellation pending(@PathVariable long id,HttpServletRequest request){return service.pending(id,auth.refundActor(request));}
    @PostMapping("/api/reservations/{id}/refunds/{refundId}/confirm-cash")
    public RefundResponseDTO confirm(@PathVariable long id,@PathVariable long refundId,
            @Valid @RequestBody CashRefundConfirmationDTO body,HttpServletRequest request) {
        return RefundResponseDTO.from(service.confirmCash(id,refundId,body.cashReturned(),auth.refundActor(request)));
    }
}
