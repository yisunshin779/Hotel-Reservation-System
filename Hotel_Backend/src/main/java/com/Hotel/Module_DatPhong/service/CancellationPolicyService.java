package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.CancellationPolicy;
import com.Hotel.Module_DatPhong.repository.CancellationPolicyRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CancellationPolicyService {
    private final CancellationPolicyRepository repository;
    private final com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities;
    public CancellationPolicyService(CancellationPolicyRepository repository,com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities){this.repository=repository;this.identities=identities;}
    @Transactional
    public CancellationPolicy get(String email,UUID account,Integer version,long type){
        identities.requireAdmin(email,account,version);
        repository.lockRoomType(type);
        return repository.policy(type).orElse(null);
    }
    @Transactional
    public CancellationPolicy save(String email,UUID account,Integer version,long type,Integer hours,BigDecimal percent){
        if(hours==null || hours<0 || percent==null || percent.signum()<0 || percent.compareTo(new BigDecimal("100"))>0 || percent.scale()>2)
            throw new IllegalArgumentException("Phải cấu hình mốc giờ miễn phí và tỷ lệ phí hủy hợp lệ.");
        long actor=identities.requireAdmin(email,account,version);
        // Booking locks the room type before inserting details. Using that same lock serializes
        // configuration changes with the trigger that snapshots the policy onto a new reservation.
        repository.lockRoomType(type);
        var policy=new CancellationPolicy(hours,percent);
        repository.save(type,policy,actor);
        return policy;
    }
}
