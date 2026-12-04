package com.Hotel.Module_TaiKhoan.service;

import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.Hotel.Module_TaiKhoan.entity.*;
import com.Hotel.Module_TaiKhoan.repository.*;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;

@Service
public class StaffAccountService {
    private final ManagementIdentityRepository identities;
    private final StaffAccountRepository staff;
    private final AccountRepository accounts;
    private final PasswordEncoder encoder;
    private final AuthService auth;
    public StaffAccountService(ManagementIdentityRepository identities,StaffAccountRepository staff,
            AccountRepository accounts,PasswordEncoder encoder,AuthService auth){
        this.identities=identities;this.staff=staff;this.accounts=accounts;this.encoder=encoder;this.auth=auth;
    }
    public record Created(UUID accountId,long userId,String role,Long branchId){}
    /** UC27 administrative resend delegates token lifetime and consumption entirely to UC03. */
    @Transactional
    public void resendPasswordLink(String email,Session session,UUID target){
        staff.serializeAdministration();
        long actor=identities.requireAdmin(email,session==null?null:session.accountId(),session==null?null:session.version());
        Account account=accounts.lockById(target).orElseThrow(()->new IllegalArgumentException("Account does not exist."));
        if(!"DA_KICH_HOAT".equals(account.getTrangThai()) || account.getMatKhau()==null || account.getMatKhau().isBlank())
            throw new com.Hotel.Module_TaiKhoan.exception.AccountConflictException("PASSWORD_LINK_UNAVAILABLE",
                "An active account with a local password is required by UC03.");
        auth.forgotPassword(account.getEmail());
        staff.auditPasswordLink(actor,session==null?null:session.accountId(),target);
    }
    @Transactional
    public Created create(String email,Session session,StaffAccountDraft draft){
        long actor=identities.requireAdmin(email,session==null?null:session.accountId(),session==null?null:session.version());
        staff.requireAvailableEmail(draft.email());
        // No temporary password is returned or mailed. Only the UC03 one-use link can set a known password.
        String hash=encoder.encode(UUID.randomUUID().toString()+UUID.randomUUID());
        Account account=new Account();account.setHoTen(draft.fullName());account.setEmail(draft.email());
        account.setSoDienThoai(draft.phone());account.setMatKhau(hash);account.setVaiTro("ROLE_"+draft.role());
        account.setTrangThai("DA_KICH_HOAT");account.setAuthProvider("LOCAL");
        account=accounts.saveAndFlush(account);
        long user=staff.createLinkedUser(account.getId(),draft,hash);
        auth.forgotPassword(account.getEmail());
        staff.auditCreated(actor,user,account.getId(),draft);
        return new Created(account.getId(),user,draft.role(),draft.branchId());
    }
}
