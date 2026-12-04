package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.NoShowFeeRule;
import com.Hotel.Module_DatPhong.repository.NoShowPolicyRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin configuration of RoomType.noShowFeeRule (OC-20.02, D-2026-12-03-01); applies to reservations booked afterwards. */
@Service
public class NoShowPolicyService {
    public static final int MAX_FEE_NIGHTS=365;
    private final NoShowPolicyRepository repository;
    private final com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities;
    public NoShowPolicyService(NoShowPolicyRepository repository,com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities){
        this.repository=repository;this.identities=identities;
    }
    private NoShowFeeRule rule(long type){
        var nights=repository.feeNights(type);
        return new NoShowFeeRule(type,nights.orElse(1),nights.isPresent());
    }
    @Transactional
    public NoShowFeeRule get(String email,UUID account,Integer version,long type){
        identities.requireAdmin(email,account,version);
        repository.lockRoomType(type);
        return rule(type);
    }
    @Transactional
    public NoShowFeeRule save(String email,UUID account,Integer version,long type,Integer feeNights){
        if(feeNights==null || feeNights<1 || feeNights>MAX_FEE_NIGHTS)
            throw new IllegalArgumentException("Số đêm đầu tính phí no-show phải từ 1 đến "+MAX_FEE_NIGHTS+".");
        long actor=identities.requireAdmin(email,account,version);
        repository.lockRoomType(type);
        repository.save(type,feeNights,actor);
        return rule(type);
    }
    /** Back to the default first night for reservations booked afterwards. */
    @Transactional
    public NoShowFeeRule reset(String email,UUID account,Integer version,long type){
        long actor=identities.requireAdmin(email,account,version);
        repository.lockRoomType(type);
        repository.remove(type,actor);
        return rule(type);
    }
}
