package com.Hotel.Module_TaiKhoan.repository;

import java.util.UUID;

/** Rechecks linked staff/admin identity and permitted branch scope inside the caller's transaction. */
public interface ManagementIdentityRepository {
    record Operator(long id,Long branchId,String role) {}
    long requireAdmin(String email,UUID account,Integer tokenVersion);
    Operator requireMaintenanceOperator(String email,UUID account,Integer tokenVersion);
    Operator requireRoomOperator(String email,UUID account,Integer tokenVersion);
    Operator requireReservationOperator(String email,UUID account,Integer tokenVersion);
    Operator requireRoomCatalogueOperator(String email,UUID account,Integer tokenVersion);
}
