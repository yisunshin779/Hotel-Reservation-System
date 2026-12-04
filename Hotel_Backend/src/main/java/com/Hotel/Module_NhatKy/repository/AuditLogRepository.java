package com.Hotel.Module_NhatKy.repository;

import com.Hotel.Module_NhatKy.entity.*;
import java.util.List;
import java.util.Optional;

/** Audit history has no mutation operations. */
public interface AuditLogRepository {
    long count(LogFilter filter);
    List<AuditLog> find(LogFilter filter, Integer limit, long offset);
    Optional<AuditLog> detail(String id);
}
