package com.Hotel.Module_TaiKhoan.entity;

import java.time.Instant;
import java.util.UUID;

/** UC27 administration view: distinguishes Account login state from linked business role/scope. */
public record ManagedAccount(UUID accountId,String fullName,String email,String phone,String accountRole,String role,
        String status,Long userId,Long branchId,String branchName,Boolean staffActive,Instant staffLockedUntil) {}
