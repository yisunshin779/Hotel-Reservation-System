package com.Hotel.Module_TaiKhoan.repository;

import java.util.UUID;
import com.Hotel.Module_TaiKhoan.entity.StaffAccountDraft;

public interface StaffAccountRepository {
    long ADMIN_CHANGE_LOCK=7_201_000_001L;
    void serializeAdministration();
    void auditPasswordLink(long actor,UUID actorAccount,UUID account);
    void requireAvailableEmail(String email);
    long createLinkedUser(UUID account,StaffAccountDraft draft,String unusablePasswordHash);
    void auditCreated(long actor,long user,UUID account,StaffAccountDraft draft);
}
