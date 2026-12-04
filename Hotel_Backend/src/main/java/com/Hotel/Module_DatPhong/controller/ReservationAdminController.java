package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.StaffReservationView;
import com.Hotel.Module_DatPhong.service.ReservationQueryService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reception/reservations")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class ReservationAdminController {
    private final ReservationQueryService service;
    private final com.Hotel.Module_DatPhong.service.ReservationCancellationService cancellations;
    private final com.Hotel.Module_Payment.service.PaymentService payments;
    private final com.Hotel.Module_DatPhong.service.ReservationCommandService commands;
    private final com.Hotel.Module_DatPhong.service.ReservationChangeService changes;
    private final com.Hotel.Module_DatPhong.service.NoShowService noShows;
    private final com.Hotel.Module_CheckInCheckOut.service.ReceptionistContext receptionistContext;
    public ReservationAdminController(ReservationQueryService service,com.Hotel.Module_DatPhong.service.ReservationCancellationService cancellations,
        com.Hotel.Module_Payment.service.PaymentService payments,com.Hotel.Module_DatPhong.service.ReservationCommandService commands,
        com.Hotel.Module_DatPhong.service.ReservationChangeService changes,com.Hotel.Module_DatPhong.service.NoShowService noShows,
        com.Hotel.Module_CheckInCheckOut.service.ReceptionistContext receptionistContext){
        this.service=service;this.cancellations=cancellations;this.payments=payments;this.commands=commands;this.changes=changes;this.noShows=noShows;this.receptionistContext=receptionistContext;
    }
    private Session session(Authentication a){return a.getDetails() instanceof Session s?s:null;}
    @GetMapping public StaffReservationView.Page search(Authentication a,@RequestParam(required=false) Long branchId,
        @RequestParam(required=false) String code,@RequestParam(required=false) String name,@RequestParam(required=false) String phone,
        @RequestParam(required=false) String email,@RequestParam(required=false) String status,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate checkInFrom,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate checkInTo,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate checkOutFrom,
        @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate checkOutTo,@RequestParam(defaultValue="1") int page){
        return service.search(a.getName(),session(a),new StaffReservationView.Filter(branchId,code,name,phone,email,status,checkInFrom,checkInTo,checkOutFrom,checkOutTo,page));
    }
    @GetMapping("/{code}") public StaffReservationView.Detail detail(Authentication a,@PathVariable String code){return service.detail(a.getName(),session(a),code);}
    @PatchMapping("/{code}/notes")
    public com.Hotel.Module_DatPhong.entity.ReservationNotes notes(Authentication a,@PathVariable String code,@RequestBody com.fasterxml.jackson.databind.JsonNode body,jakarta.servlet.http.HttpServletRequest http){
        if(!body.isObject()||!body.has("expectedVersion")||!body.path("expectedVersion").isIntegralNumber()||!body.path("expectedVersion").canConvertToInt()
            ||!body.has("specialRequests")||(!body.path("specialRequests").isNull()&&!body.path("specialRequests").isTextual()))
            throw new IllegalArgumentException("Send expectedVersion and specialRequests (text or null).");
        var fields=body.fieldNames();while(fields.hasNext())if(!java.util.Set.of("expectedVersion","specialRequests").contains(fields.next()))
            throw new IllegalArgumentException("Only reservation notes may be changed through this operation.");
        return commands.updateNotes(a.getName(),session(a),code,body.path("expectedVersion").intValue(),body.path("specialRequests").isNull()?null:body.path("specialRequests").textValue(),http.getRemoteAddr());
    }
    public record GuestContactUpdate(Integer expectedVersion,String fullName,String email,String phone){}
    @PatchMapping("/{code}/guest-contact")
    public com.Hotel.Module_DatPhong.entity.ReservationGuestContact guestContact(Authentication a,@PathVariable String code,
            @RequestBody GuestContactUpdate body,jakarta.servlet.http.HttpServletRequest http){
        return commands.updateGuestContact(a.getName(),session(a),code,body==null?null:body.expectedVersion(),
            body==null?null:body.fullName(),body==null?null:body.email(),body==null?null:body.phone(),http.getRemoteAddr());
    }
    public record Waiver(boolean waiveFee,String waiverReason){}
    public record Cancel(String reason,boolean waiveFee,String waiverReason,java.math.BigDecimal expectedFee,java.math.BigDecimal expectedRefundTotal){}
    @PostMapping("/{code}/cancellation-preview")
    public com.Hotel.Module_DatPhong.service.ReservationCancellationService.StaffPreview preview(Authentication a,@PathVariable String code,@RequestBody Waiver body){
        return cancellations.previewByStaff(a.getName(),session(a),code,body.waiveFee(),body.waiverReason());
    }
    @PostMapping("/{code}/cancel")
    public com.Hotel.Module_DatPhong.entity.ReservationCancellation cancel(Authentication a,@PathVariable String code,
        @RequestHeader("Idempotency-Key") java.util.UUID key,@RequestBody Cancel body,jakarta.servlet.http.HttpServletRequest http){
        return cancellations.confirmByStaff(a.getName(),session(a),code,key,body.reason(),body.waiveFee(),body.waiverReason(),body.expectedFee(),body.expectedRefundTotal(),http.getRemoteAddr());
    }
    public record Collection(java.math.BigDecimal amount,String method,String businessKey,boolean received,boolean independentObligation){}
    @PostMapping("/{code}/payments")
    public com.Hotel.Module_Payment.service.PaymentService.CollectedPayment collect(Authentication a,@PathVariable String code,@RequestBody Collection body,
        jakarta.servlet.http.HttpServletRequest http){
        return payments.recordCollectedPayment(code,body.amount(),body.method(),body.businessKey(),body.received(),body.independentObligation(),a.getName(),session(a),http.getRemoteAddr());
    }
    public record ChangeConfirmation(com.Hotel.Module_DatPhong.entity.ReservationChange.Target target,Long expectedVersion,String quoteToken){}
    @PostMapping("/{code}/change-preview")
    public com.Hotel.Module_DatPhong.entity.ReservationChange.Quote changePreview(Authentication a,@PathVariable String code,
        @RequestBody com.Hotel.Module_DatPhong.entity.ReservationChange.Target target){
        return changes.previewByStaff(a.getName(),session(a),code,target);
    }
    @PostMapping("/{code}/change")
    public com.Hotel.Module_DatPhong.entity.ReservationChange.Result change(Authentication a,@PathVariable String code,
        @RequestHeader("Idempotency-Key") java.util.UUID key,@RequestBody ChangeConfirmation body,jakarta.servlet.http.HttpServletRequest http){
        return changes.confirmByStaff(a.getName(),session(a),code,key,body==null?null:body.target(),body==null?null:body.expectedVersion(),
            body==null?null:body.quoteToken(),http.getRemoteAddr());
    }
    public record RestoreNoShow(String reason){}
    @PostMapping("/{code}/no-show/restore")
    public com.Hotel.Module_DatPhong.entity.NoShowRestoration restoreNoShow(@PathVariable String code,@RequestBody RestoreNoShow body,
        jakarta.servlet.http.HttpServletRequest http){
        return noShows.restore(code,body==null?null:body.reason(),receptionistContext.current(http));
    }
    @ExceptionHandler(com.Hotel.Module_Payment.entity.PaymentException.class)
    public org.springframework.http.ResponseEntity<?> paymentError(com.Hotel.Module_Payment.entity.PaymentException ex){return org.springframework.http.ResponseEntity.status(ex.status()).body(java.util.Map.of("code",ex.code(),"message",ex.getMessage()));}
    @ExceptionHandler(com.Hotel.Module_CheckInCheckOut.entity.StayException.class)
    public org.springframework.http.ResponseEntity<?> ledgerError(com.Hotel.Module_CheckInCheckOut.entity.StayException ex){return org.springframework.http.ResponseEntity.status(ex.status()).body(java.util.Map.of("code",ex.code(),"message",ex.getMessage()));}
    @ExceptionHandler({org.springframework.dao.DataIntegrityViolationException.class,org.springframework.dao.ConcurrencyFailureException.class})
    public org.springframework.http.ResponseEntity<?> paymentConflict(Exception ex){return org.springframework.http.ResponseEntity.status(409).body(java.util.Map.of("code","CONCURRENT_CHANGE","message","Payment data changed; reload before retrying."));}
}
