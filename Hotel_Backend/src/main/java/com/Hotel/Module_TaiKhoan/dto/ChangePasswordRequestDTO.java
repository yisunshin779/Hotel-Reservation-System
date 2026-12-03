package com.Hotel.Module_TaiKhoan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequestDTO(
        @NotBlank(message = "Vui lòng nhập mật khẩu hiện tại")
        String matKhauHienTai,
        @NotBlank(message = "Vui lòng nhập mật khẩu mới")
        @Size(min = 8, message = "Mật khẩu mới phải có ít nhất 8 ký tự")
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d)[A-Za-z\\d]{8,}$",
                 message = "Mật khẩu mới phải gồm chữ Latin và số, không chứa ký tự đặc biệt")
        String matKhauMoi,
        @NotBlank(message = "Vui lòng nhập lại mật khẩu mới")
        String nhapLaiMatKhauMoi
) {}
