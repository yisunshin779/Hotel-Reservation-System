package com.Hotel.Module_DichVu.controller;

import com.Hotel.Module_DichVu.entity.ServiceOffering;
import com.Hotel.Module_DichVu.service.ServiceCatalogueService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/management/services")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class ServiceCatalogueController {
    public record Create(long branchId,String name,String category,String unit,BigDecimal price){}
    public record Price(BigDecimal price,Long expectedVersion){}
    public record Version(Long expectedVersion){}
    private final ServiceCatalogueService service;
    public ServiceCatalogueController(ServiceCatalogueService service){this.service=service;}
    private JwtTokenProvider.Session session(Authentication auth){return auth.getDetails() instanceof JwtTokenProvider.Session s?s:null;}
    @GetMapping public List<ServiceOffering> list(@RequestParam long branchId,@RequestParam(required=false)String category,Authentication auth){return service.list(branchId,category,auth.getName(),session(auth));}
    @GetMapping("/{id}") public ServiceOffering get(@PathVariable long id,Authentication auth){return service.get(id,auth.getName(),session(auth));}
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public ServiceOffering create(@RequestBody Create body,Authentication auth){return service.create(body.branchId(),body.name(),body.category(),body.unit(),body.price(),auth.getName(),session(auth));}
    @PutMapping("/{id}/price") public ServiceOffering price(@PathVariable long id,@RequestBody Price body,Authentication auth){return service.price(id,body.expectedVersion(),body.price(),auth.getName(),session(auth));}
    @PostMapping("/{id}/stop") public ServiceOffering stop(@PathVariable long id,@RequestBody Version body,Authentication auth){return service.stop(id,body.expectedVersion(),auth.getName(),session(auth));}
    @DeleteMapping("/{id}") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id,@RequestParam Long expectedVersion,Authentication auth){service.delete(id,expectedVersion,auth.getName(),session(auth));}
}
