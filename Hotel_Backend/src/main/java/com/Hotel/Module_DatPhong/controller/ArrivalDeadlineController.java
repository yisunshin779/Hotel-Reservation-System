package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.ArrivalDeadline;
import com.Hotel.Module_DatPhong.service.ArrivalDeadlineService;
import com.Hotel.Module_CheckInCheckOut.service.ReceptionistContext;
import com.Hotel.Module_CheckInCheckOut.entity.StayException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class ArrivalDeadlineController {
    public record Request(Instant deadline,Long expectedVersion,String reason) {}
    private final ArrivalDeadlineService service;private final ReceptionistContext auth;
    public ArrivalDeadlineController(ArrivalDeadlineService service,ReceptionistContext auth){this.service=service;this.auth=auth;}
    @GetMapping("/api/reservations/{id}/arrival-deadline")
    public ArrivalDeadline get(@PathVariable long id,HttpServletRequest request){return service.get(id,auth.current(request));}
    @PutMapping("/api/reservations/{id}/arrival-deadline")
    public ArrivalDeadline extend(@PathVariable long id,@RequestBody Request body,HttpServletRequest request){
        return service.extend(id,body.deadline(),body.expectedVersion(),body.reason(),auth.current(request));
    }
    @ExceptionHandler(StayException.class)
    public org.springframework.http.ResponseEntity<?> stay(StayException ex){return org.springframework.http.ResponseEntity.status(ex.status()).body(java.util.Map.of("code",ex.code(),"message",ex.getMessage()));}
}
