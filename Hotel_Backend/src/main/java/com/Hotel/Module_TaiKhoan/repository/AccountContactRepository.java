package com.Hotel.Module_TaiKhoan.repository;

import java.util.UUID;

/** Persistence boundary for UC04; the application service owns verification and account state. */
public interface AccountContactRepository {
    boolean emailOccupied(UUID account,String email);
    void synchronizeEmail(UUID account,String email);
    void audit(UUID account,String action,String beforeEmail,String afterEmail);
}
