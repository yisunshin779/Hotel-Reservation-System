package com.Hotel.Module_BaoTri.security;

import com.Hotel.Module_Report.security.ReportIdentityService;
import com.Hotel.Module_TaiKhoan.security.LinkedHotelIdentity;
import com.Hotel.config.BasicAuthPolicy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class MaintenanceSecurityConfig {
    @Bean @Order(0)
    SecurityFilterChain maintenanceSecurity(HttpSecurity http,ReportIdentityService users,@Qualifier("reportPasswordEncoder")PasswordEncoder encoder,
            LinkedHotelIdentity linked,BasicAuthPolicy basic)throws Exception{
        var provider=new DaoAuthenticationProvider();provider.setUserDetailsService(users);provider.setPasswordEncoder(encoder);linked.configure(http);
        http.securityMatcher("/api/v1/maintenance/**").authenticationManager(new ProviderManager(provider)).csrf(csrf->csrf.disable())
            .requestCache(cache->cache.disable()).sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a->a.anyRequest().hasAnyRole("ADMIN","RECEPTIONIST"));
        basic.apply(http,"Maintenance","{\"code\":\"AUTHENTICATION_REQUIRED\",\"message\":\"Authentication required\"}");return http.build();
    }
}
