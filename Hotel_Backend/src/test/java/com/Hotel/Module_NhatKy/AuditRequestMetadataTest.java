package com.Hotel.Module_NhatKy;

import com.Hotel.Module_NhatKy.repository.AuditRequestMetadata;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.*;
import static org.junit.jupiter.api.Assertions.*;

class AuditRequestMetadataTest {
    @Test void usesDirectPeerAndNeverClientForwardingHeaders(){
        var previous=RequestContextHolder.getRequestAttributes();
        try{
            var request=new MockHttpServletRequest();request.setRemoteAddr("203.0.113.81");
            request.addHeader("X-Forwarded-For","198.51.100.99");request.addHeader("Forwarded","for=198.51.100.98");
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
            assertEquals("203.0.113.81",AuditRequestMetadata.remoteAddress());
            RequestContextHolder.resetRequestAttributes();assertNull(AuditRequestMetadata.remoteAddress());
        }finally{RequestContextHolder.setRequestAttributes(previous);}
    }
}
