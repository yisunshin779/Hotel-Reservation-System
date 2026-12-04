package com.Hotel.Module_TaiKhoan;

import com.Hotel.Module_TaiKhoan.dto.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CredentialLoggingTest {
    @Test void requestDiagnosticsNeverIncludeCredentialValues(){
        String old="OldSampleSecret123",next="NextSampleSecret456";
        String diagnostics=new ChangePasswordRequestDTO(old,next,next).toString()
            +new ChangeEmailRequestDTO("contact@example.test",old);
        assertFalse(diagnostics.contains(old));assertFalse(diagnostics.contains(next));
        assertTrue(diagnostics.contains("REDACTED"));
    }
}
