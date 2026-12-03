package com.Hotel.Module_TaiKhoan.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class RegistrationRequestDTO {

    @NotBlank(message = "Họ và tên không được để trống")
    private String hoTen;

    @NotBlank(message = "Email không được để trống")
    @Email(message = "Email không đúng định dạng")
    private String email;

    @NotBlank(message = "Số điện thoại không được để trống")
    @Pattern(regexp = "^(0[3|5|7|8|9])+([0-9]{8})$", message = "Số điện thoại không hợp lệ")
    private String soDienThoai;

    @NotBlank(message = "Mật khẩu không được để trống")
    @Size(min = 8, message = "Mật khẩu phải có ít nhất 8 ký tự")
    @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d)[A-Za-z\\d]{8,}$", message = "Mật khẩu phải bao gồm cả chữ và số")
    private String matKhau;

    @NotBlank(message = "Vui lòng nhập lại mật khẩu")
    private String nhapLaiMatKhau;

    @jakarta.validation.constraints.NotNull
    @Pattern(regexp="GUEST|RECEPTIONIST|MANAGER|ADMIN|HOUSEKEEPING", message="Vai trò không hợp lệ")
    private String role = "GUEST";
    @jakarta.validation.constraints.Positive
    private Long branchId;
    @Size(max=500)
    private String reason;
    public String getRole() { return role; }
    public void setRole(String role) { this.role=role; }
    public Long getBranchId() { return branchId; }
    public void setBranchId(Long branchId) { this.branchId=branchId; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason=reason; }

    // Getters và Setters
    public String getHoTen() { return hoTen; }
    public void setHoTen(String hoTen) { this.hoTen = hoTen; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getSoDienThoai() { return soDienThoai; }
    public void setSoDienThoai(String soDienThoai) { this.soDienThoai = soDienThoai; }
    public String getMatKhau() { return matKhau; }
    public void setMatKhau(String matKhau) { this.matKhau = matKhau; }
    public String getNhapLaiMatKhau() { return nhapLaiMatKhau; }
    public void setNhapLaiMatKhau(String nhapLaiMatKhau) { this.nhapLaiMatKhau = nhapLaiMatKhau; }
}