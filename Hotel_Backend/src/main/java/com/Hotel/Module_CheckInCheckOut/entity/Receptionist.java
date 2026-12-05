package com.Hotel.Module_CheckInCheckOut.entity;

public record Receptionist(long id, Long branchId, String role) {
    public void authorize(long targetBranch) {
        if (!"ADMIN".equals(role) && (!"RECEPTIONIST".equals(role) || branchId == null || branchId != targetBranch))
            throw new StayException(403, "FORBIDDEN", "Chỉ lễ tân của chi nhánh được thực hiện thao tác này.");
    }
    public void authorizeRefund(long targetBranch) {
        if ("ADMIN".equals(role)) return;
        if (("RECEPTIONIST".equals(role) || "MANAGER".equals(role)) && branchId != null && branchId == targetBranch) return;
        throw new StayException(403, "FORBIDDEN", "Tài khoản không có quyền xử lý hoàn tiền tại chi nhánh này.");
    }
}
