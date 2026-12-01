package com.Hotel.Module_TaiKhoan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record ChangePasswordRequestDTO(@NotBlank String matKhauCu,
        @NotBlank @Pattern(regexp="^(?=.*[A-Za-z])(?=.*[0-9]).{8,}$") String matKhauMoi,
        @NotBlank String nhapLaiMatKhauMoi) {
    @Override public String toString(){return "ChangePasswordRequestDTO[credentials=REDACTED]";}
}
