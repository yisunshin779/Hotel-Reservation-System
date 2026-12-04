package com.Hotel.Module_NhatKy.repository;

import com.Hotel.Module_NhatKy.entity.SecurityAuditEvent;
import java.util.UUID;

/** Append operations are separate from the read-only history repository. */
public interface SecurityAuditRepository {
    UUID accountId(String email);
    Long userId(String email);
    void appendAccount(SecurityAuditEvent event);
    void appendBusiness(SecurityAuditEvent event);
}
