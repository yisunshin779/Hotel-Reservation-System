package com.Hotel.Module_CheckInCheckOut.controller;

import com.Hotel.Module_CheckInCheckOut.entity.ServiceUsage;
import com.Hotel.Module_CheckInCheckOut.repository.ServiceUsageRepository;
import com.Hotel.Module_CheckInCheckOut.service.ReceptionistContext;
import com.Hotel.Module_CheckInCheckOut.service.ServiceUsageService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.*;

/** UC18 controller boundary; pricing, transaction and state checks live below this layer. */
@RestController
@RequestMapping("/api/reservations/{id}/services")
public class ServiceController {
    public record Add(@Positive long serviceId,@Positive int quantity,Instant usedAt,String note) {}
    public record Edit(@Positive int quantity,Instant usedAt,String note,@NotBlank String reason) {}
    public record Remove(@NotBlank String reason) {}
    private final ServiceUsageService service;
    private final ReceptionistContext auth;
    public ServiceController(ServiceUsageService service,ReceptionistContext auth) { this.service=service; this.auth=auth; }
    @GetMapping("/catalogue")
    public List<ServiceUsageRepository.Offering> catalogue(@PathVariable long id,HttpServletRequest request) {
        return service.catalogue(id,auth.current(request));
    }
    @GetMapping
    public List<ServiceUsage> list(@PathVariable long id,HttpServletRequest request) { return service.list(id,auth.current(request)); }
    @PostMapping
    @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public ServiceUsage add(@PathVariable long id,@Valid @RequestBody Add body,HttpServletRequest request) {
        return service.add(id,body.serviceId(),body.quantity(),body.usedAt(),body.note(),auth.current(request));
    }
    @PutMapping("/{usage}")
    public ServiceUsage edit(@PathVariable long id,@PathVariable long usage,@Valid @RequestBody Edit body,HttpServletRequest request) {
        return service.edit(id,usage,body.quantity(),body.usedAt(),body.note(),body.reason(),auth.current(request));
    }
    @PostMapping("/{usage}/void")
    public ServiceUsage remove(@PathVariable long id,@PathVariable long usage,@Valid @RequestBody Remove body,HttpServletRequest request) {
        return service.remove(id,usage,body.reason(),auth.current(request));
    }
}
