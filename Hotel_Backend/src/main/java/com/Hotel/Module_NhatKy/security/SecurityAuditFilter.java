package com.Hotel.Module_NhatKy.security;

import com.Hotel.Module_NhatKy.service.SecurityAuditService;
import com.Hotel.Module_NhatKy.entity.SecurityAuditEvent.Method;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/** Installed inside each security chain; not registered as a second servlet filter. */
public class SecurityAuditFilter extends OncePerRequestFilter {
    public static final String LOGIN_HANDLED=SecurityAuditFilter.class.getName()+".LOGIN_HANDLED";
    private final SecurityAuditService audit;
    public SecurityAuditFilter(SecurityAuditService audit){this.audit=audit;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws IOException,ServletException {
        chain.doFilter(request,response);
        var auth=SecurityContextHolder.getContext().getAuthentication();
        boolean authenticated=auth!=null&&auth.isAuthenticated()&&!(auth instanceof AnonymousAuthenticationToken);
        String header=request.getHeader("Authorization");
        boolean basic=header!=null&&header.regionMatches(true,0,"Basic ",0,6);
        if(response.getStatus()>=400 && request.getAttribute(LOGIN_HANDLED)==null){
            String uri=request.getRequestURI();
            if(uri.equals(request.getContextPath()+"/api/v1/auth/login"))audit.login(null,false,Method.LOCAL,request.getRemoteAddr());
            else if(uri.equals(request.getContextPath()+"/api/v1/auth/google"))audit.login(null,false,Method.GOOGLE,request.getRemoteAddr());
        }
        if(basic){
            if(authenticated)audit.login(auth.getName(),true,Method.BASIC,request.getRemoteAddr());
            else if(response.getStatus()==401)audit.login(null,false,Method.BASIC,request.getRemoteAddr());
        }
        if(response.getStatus()==403){
            UUID account=authenticated&&auth.getDetails() instanceof JwtTokenProvider.Session s?s.accountId():null;
            Method method=account!=null?Method.BEARER:authenticated&&basic?Method.BASIC:Method.ANONYMOUS;
            Object pattern=request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            String resource=pattern instanceof String s?s:area(request.getRequestURI());
            audit.denied(account,authenticated?auth.getName():null,method,request.getRemoteAddr(),resource,request.getMethod());
        }
    }
    /** No raw URI or query is stored when authorization stopped the request before route matching. */
    private static String area(String uri){
        for(String prefix:new String[]{"/api/v1/management/","/api/v1/maintenance/","/api/v1/admin/","/api/v1/accounts/","/api/v1/bookings/","/api/reservations/","/api/reports/"})
            if(uri.startsWith(prefix))return prefix+"**";
        return "UNMATCHED_ROUTE";
    }
}
