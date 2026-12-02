package com.Hotel.Module_ChiNhanh.controller;

import com.Hotel.Module_ChiNhanh.entity.Branch;
import com.Hotel.Module_ChiNhanh.repository.BranchRepository;
import com.Hotel.Module_ChiNhanh.service.BranchService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.time.LocalTime;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/management/branches")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class BranchController {
    public record Request(String name,String address,String city,String phone,LocalTime checkinTime,LocalTime checkoutTime,Long expectedVersion){
        BranchRepository.Information values(){return new BranchRepository.Information(name,address,city,phone,checkinTime,checkoutTime);}
    }
    private final BranchService service;
    public BranchController(BranchService service){this.service=service;}
    private JwtTokenProvider.Session session(Authentication auth){return auth.getDetails() instanceof JwtTokenProvider.Session s?s:null;}
    @GetMapping public List<Branch> list(Authentication auth){return service.list(auth.getName(),session(auth));}
    @GetMapping("/{id}") public Branch get(@PathVariable long id,Authentication auth){return service.get(id,auth.getName(),session(auth));}
    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Branch create(@RequestBody Request body,Authentication auth){return service.create(body.values(),auth.getName(),session(auth));}
    @PutMapping("/{id}")
    public Branch update(@PathVariable long id,@RequestBody Request body,Authentication auth){return service.update(id,body.expectedVersion(),body.values(),auth.getName(),session(auth));}
    @PostMapping("/{id}/deactivate")
    public Branch deactivate(@PathVariable long id,@RequestBody Version body,Authentication auth){return service.deactivate(id,body==null?null:body.expectedVersion(),auth.getName(),session(auth));}
    public record Version(Long expectedVersion){}
}
