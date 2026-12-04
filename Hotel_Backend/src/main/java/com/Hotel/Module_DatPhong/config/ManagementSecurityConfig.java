package com.Hotel.Module_DatPhong.config;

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
public class ManagementSecurityConfig {
    @Bean @Order(0)
    SecurityFilterChain managementSecurity(HttpSecurity http,ReportIdentityService identities,
            @Qualifier("reportPasswordEncoder") PasswordEncoder encoder,LinkedHotelIdentity linked,BasicAuthPolicy basic) throws Exception {
        var provider=new DaoAuthenticationProvider();provider.setUserDetailsService(identities);provider.setPasswordEncoder(encoder);
        linked.configure(http);
        http.securityMatcher("/api/v1/management/**").authenticationManager(new ProviderManager(provider))
                .csrf(csrf->csrf.disable()).requestCache(cache->cache.disable())
                .sessionManagement(session->session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth->auth.anyRequest().hasRole("ADMIN"));
        basic.apply(http,"Management","{\"code\":\"AUTHENTICATION_REQUIRED\",\"message\":\"Authentication required\"}");
        return http.build();
    }
}
