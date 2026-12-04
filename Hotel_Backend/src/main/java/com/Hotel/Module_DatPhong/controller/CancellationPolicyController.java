package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.CancellationPolicy;
import com.Hotel.Module_DatPhong.service.CancellationPolicyService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/management/room-types/{id}/cancellation-policy")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class CancellationPolicyController {
    public record Request(@NotNull @PositiveOrZero Integer freeBeforeHours,
            @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=2) BigDecimal lateFeePercent) {}
    private final CancellationPolicyService service;
    public CancellationPolicyController(CancellationPolicyService service){this.service=service;}
    private JwtTokenProvider.Session proof(Authentication auth){return auth.getDetails() instanceof JwtTokenProvider.Session session?session:null;}
    @GetMapping
    public CancellationPolicy get(@PathVariable long id,Authentication auth){
        var session=proof(auth);return service.get(auth.getName(),session==null?null:session.accountId(),session==null?null:session.version(),id);
    }
    @PutMapping
    public CancellationPolicy save(@PathVariable long id,Authentication auth,@Valid @RequestBody Request body){
        var session=proof(auth);return service.save(auth.getName(),session==null?null:session.accountId(),session==null?null:session.version(),
                id,body.freeBeforeHours(),body.lateFeePercent());
    }
}
