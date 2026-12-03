package com.Hotel.Module_TaiKhoan.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public class LoginRequestDTO {

    @NotBlank(message = "Email không được để trống")
    @Email(message = "Email không đúng định dạng")
    private String email;

    @NotBlank(message = "Mật khẩu không được để trống")
    private String matKhau;

    @jakarta.validation.constraints.Pattern(regexp="GUEST|RECEPTIONIST|MANAGER|ADMIN|HOUSEKEEPING", message="Vai trò không hợp lệ")
    private String role;
    public String getRole() { return role; }
    public void setRole(String role) { this.role=role; }

    // Getters và Setters
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getMatKhau() { return matKhau; }
    public void setMatKhau(String matKhau) { this.matKhau = matKhau; }
}