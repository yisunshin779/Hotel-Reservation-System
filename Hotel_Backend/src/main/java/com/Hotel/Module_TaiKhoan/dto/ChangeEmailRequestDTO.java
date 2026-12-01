package com.Hotel.Module_TaiKhoan.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangeEmailRequestDTO(@NotBlank @Email @Size(max=100) String emailMoi,
        @NotBlank String matKhauHienTai) {
    @Override public String toString(){return "ChangeEmailRequestDTO[credentials=REDACTED]";}
}
