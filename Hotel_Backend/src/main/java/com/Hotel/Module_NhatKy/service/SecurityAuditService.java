package com.Hotel.Module_NhatKy.service;

import com.Hotel.Module_NhatKy.entity.SecurityAuditEvent;
import com.Hotel.Module_NhatKy.entity.SecurityAuditEvent.Action;
import com.Hotel.Module_NhatKy.entity.SecurityAuditEvent.Method;
import com.Hotel.Module_NhatKy.repository.SecurityAuditRepository;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SecurityAuditService {
    private final SecurityAuditRepository repository;
    private final boolean enabled;
    public SecurityAuditService(SecurityAuditRepository repository,@Value("${hotel.booking.canonical-enabled:false}")boolean enabled){this.repository=repository;this.enabled=enabled;}
    /** Called after authentication's transaction has ended, including rejected attempts. */
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void login(String email,boolean success,Method method,String ip){
        if(!enabled)return;
        Action action=success?Action.LOGIN_SUCCESS:Action.LOGIN_FAILED;
        if(method==Method.BASIC){
            Long user=success?repository.userId(email):null;
            repository.appendBusiness(new SecurityAuditEvent(null,null,user,action,method,ip,null,null));
        }else{
            UUID target=repository.accountId(email);
            repository.appendAccount(new SecurityAuditEvent(success?target:null,target,null,action,method,ip,null,null));
        }
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public void denied(UUID account,String verifiedEmail,Method method,String ip,String resource,String httpMethod){
        if(!enabled)return;
        var event=new SecurityAuditEvent(account,account,account==null&&method==Method.BASIC?repository.userId(verifiedEmail):null,
                Action.ACCESS_DENIED,method,ip,resource,httpMethod);
        if(method==Method.BASIC)repository.appendBusiness(event);else repository.appendAccount(event);
    }
}
