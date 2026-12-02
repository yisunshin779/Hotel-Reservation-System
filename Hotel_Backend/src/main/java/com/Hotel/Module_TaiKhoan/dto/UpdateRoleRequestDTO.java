package com.Hotel.Module_TaiKhoan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public class UpdateRoleRequestDTO {

    @NotBlank(message = "Vai trò không được để trống")
    @Pattern(
        regexp = "^(ROLE_USER|ROLE_RECEPTIONIST|ROLE_HOUSEKEEPING|ROLE_ADMIN)$",
        message = "Vai trò không hợp lệ. Chỉ chấp nhận: ROLE_USER, ROLE_RECEPTIONIST, ROLE_ADMIN"
    )
    private String vaiTro;
    private Long branchId;

    public String getVaiTro() { return vaiTro; }
    public void setVaiTro(String vaiTro) { this.vaiTro = vaiTro; }
    public Long getBranchId() { return branchId; }
    public void setBranchId(Long branchId) { this.branchId = branchId; }
}
