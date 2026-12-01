package com.Hotel.Module_TaiKhoan.dto;

import jakarta.validation.constraints.*;
import java.util.Locale;
import com.Hotel.Module_TaiKhoan.entity.StaffAccountDraft;

public record CreateStaffAccountRequest(
    @NotBlank @Size(max=255) String fullName,
    @NotBlank @Email @Size(max=100) String email,
    @NotBlank @Size(max=20) @Pattern(regexp="^(0|\\+84)[0-9]{9}$") String phone,
    @NotBlank String role,Long branchId) {
    public CreateStaffAccountRequest {
        fullName=fullName==null?null:fullName.strip();
        email=email==null?null:email.strip().toLowerCase(Locale.ROOT);
        phone=phone==null?null:phone.strip();
    }
    public StaffAccountDraft draft(){return new StaffAccountDraft(fullName,email,phone,role,branchId);}
}
