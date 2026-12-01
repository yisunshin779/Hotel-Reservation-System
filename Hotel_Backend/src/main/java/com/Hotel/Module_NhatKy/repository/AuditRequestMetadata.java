package com.Hotel.Module_NhatKy.repository;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Infrastructure metadata only. Never infer an actor or trust client-supplied forwarding headers. */
public final class AuditRequestMetadata {
    private AuditRequestMetadata(){}
    public static String remoteAddress(){
        var attributes=RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet?servlet.getRequest().getRemoteAddr():null;
    }
}
