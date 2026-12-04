package com.Hotel.Module_TaiKhoan.service;

import com.Hotel.Module_TaiKhoan.entity.ManagedAccount;
import com.Hotel.Module_TaiKhoan.repository.*;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ManagedAccountService {
    private final ManagedAccountRepository repository;private final ManagementIdentityRepository identities;
    public ManagedAccountService(ManagedAccountRepository repository,ManagementIdentityRepository identities){this.repository=repository;this.identities=identities;}
    @Transactional
    public List<ManagedAccount> list(String email,Session session,String role,String status,Long branch){
        identities.requireAdmin(email,session==null?null:session.accountId(),session==null?null:session.version());
        role=role==null||role.isBlank()?null:role.strip();status=status==null||status.isBlank()?null:status.strip();
        if((role!=null&&!Set.of("GUEST","RECEPTIONIST","HOUSEKEEPING","MANAGER","ADMIN").contains(role))
            ||(status!=null&&!Set.of("CHO_XAC_THUC","DA_KICH_HOAT","BI_KHOA").contains(status))||(branch!=null&&branch<=0))
            throw new IllegalArgumentException("Invalid account role, status or branch filter.");
        return repository.find(role,status,branch);
    }
}
