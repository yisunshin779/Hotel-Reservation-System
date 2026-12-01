package com.Hotel.Module_NhatKy.repository;

import com.Hotel.Module_NhatKy.entity.SecurityAuditEvent;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcSecurityAuditRepository implements SecurityAuditRepository {
    private final JdbcTemplate jdbc;
    public JdbcSecurityAuditRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public UUID accountId(String email){
        if(email==null)return null;
        return jdbc.query("SELECT id FROM hotel.account WHERE email=?",(rs,row)->rs.getObject(1,UUID.class),email).stream().findFirst().orElse(null);
    }
    public Long userId(String email){
        if(email==null)return null;
        return jdbc.query("SELECT id FROM hotel.users WHERE email=? AND deleted_at IS NULL",(rs,row)->rs.getLong(1),email).stream().findFirst().orElse(null);
    }
    public void appendAccount(SecurityAuditEvent e){
        jdbc.update("""
            INSERT INTO hotel.account_audit_logs(actor_account_id,target_account_id,action,ip,after_data)
            VALUES(?,?,?,CAST(? AS inet),jsonb_build_object('method',?::text,'resource',?::text,'httpMethod',?::text))
            """,e.actorAccountId(),e.targetAccountId(),e.action().name(),e.ip(),e.method().name(),e.resource(),e.httpMethod());
    }
    public void appendBusiness(SecurityAuditEvent e){
        jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,ip,after_data)
            VALUES(?,?,'authentication',CAST(? AS inet),jsonb_build_object('method',?::text,'resource',?::text,'httpMethod',?::text))
            """,e.actorUserId(),e.action().name(),e.ip(),e.method().name(),e.resource(),e.httpMethod());
    }
}
