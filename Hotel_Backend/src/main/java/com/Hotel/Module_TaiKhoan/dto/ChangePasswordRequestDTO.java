package com.Hotel.Module_TaiKhoan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ChangePasswordRequestDTO(@NotBlank @com.fasterxml.jackson.annotation.JsonAlias("matKhauHienTai") String matKhauCu,
        @NotBlank @Pattern(regexp="^(?=.*[A-Za-z])(?=.*[0-9]).{8,}$") String matKhauMoi,
        @NotBlank String nhapLaiMatKhauMoi) {
    public String matKhauHienTai(){return matKhauCu;}
    @Override public String toString(){return "ChangePasswordRequestDTO[credentials=REDACTED]";}
}
