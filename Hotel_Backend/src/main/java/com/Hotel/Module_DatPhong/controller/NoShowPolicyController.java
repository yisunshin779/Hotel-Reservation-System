package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.NoShowFeeRule;
import com.Hotel.Module_DatPhong.service.NoShowPolicyService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** UC20 RoomType.noShowFeeRule; separate from the UC10/11 cancellation policy endpoint. */
@RestController
@RequestMapping("/api/v1/management/room-types/{id}/no-show-policy")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class NoShowPolicyController {
    public record Request(@NotNull @Min(1) @Max(NoShowPolicyService.MAX_FEE_NIGHTS) Integer feeNights) {}
    private final NoShowPolicyService service;
    public NoShowPolicyController(NoShowPolicyService service){this.service=service;}
    private JwtTokenProvider.Session proof(Authentication auth){return auth.getDetails() instanceof JwtTokenProvider.Session session?session:null;}
    @GetMapping
    public NoShowFeeRule get(@PathVariable long id,Authentication auth){
        var session=proof(auth);return service.get(auth.getName(),session==null?null:session.accountId(),session==null?null:session.version(),id);
    }
    @PutMapping
    public NoShowFeeRule save(@PathVariable long id,Authentication auth,@Valid @RequestBody Request body){
        var session=proof(auth);return service.save(auth.getName(),session==null?null:session.accountId(),session==null?null:session.version(),id,body.feeNights());
    }
    @DeleteMapping
    public NoShowFeeRule reset(@PathVariable long id,Authentication auth){
        var session=proof(auth);return service.reset(auth.getName(),session==null?null:session.accountId(),session==null?null:session.version(),id);
    }
}
