package com.Hotel.Module_TaiKhoan.service;

import com.Hotel.Module_TaiKhoan.dto.*;
import com.Hotel.Module_NhatKy.service.SecurityAuditService;
import com.Hotel.Module_NhatKy.entity.SecurityAuditEvent.Method;
import org.springframework.stereotype.Service;

/** Coordinates login and its audit after the underlying authentication transaction completes. */
@Service
public class AuditedLoginService {
    private final AuthService authentication;
    private final SecurityAuditService audit;
    public AuditedLoginService(AuthService authentication,SecurityAuditService audit){this.authentication=authentication;this.audit=audit;}
    public AuthResponseDTO local(LoginRequestDTO request,String ip){
        AuthResponseDTO response;
        try{response=authentication.login(request);}
        catch(IllegalArgumentException|IllegalStateException rejected){audit.login(request.getEmail(),false,Method.LOCAL,ip);throw rejected;}
        audit.login(response.getEmail(),true,Method.LOCAL,ip);return response;
    }
    public AuthResponseDTO google(String idToken,String ip){
        AuthResponseDTO response;
        try{response=authentication.loginWithGoogle(idToken);}
        catch(IllegalArgumentException|IllegalStateException rejected){audit.login(null,false,Method.GOOGLE,ip);throw rejected;}
        audit.login(response.getEmail(),true,Method.GOOGLE,ip);return response;
    }
}
