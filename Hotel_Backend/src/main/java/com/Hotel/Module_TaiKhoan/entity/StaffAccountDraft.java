package com.Hotel.Module_TaiKhoan.entity;

import java.util.Set;

/** UC27 staff roles and branch assignment approved by the project owner. */
public record StaffAccountDraft(String fullName,String email,String phone,String role,Long branchId) {
    public StaffAccountDraft {
        if(role==null || !Set.of("RECEPTIONIST","HOUSEKEEPING","ADMIN").contains(role))
            throw new StaffAccountException("role","UC27 only creates receptionist, housekeeping or Admin accounts.");
        if("ADMIN".equals(role) ? branchId!=null : branchId==null || branchId<=0)
            throw new StaffAccountException("branchId","Branch staff require a branch; chain Admin must not have one.");
    }
}
