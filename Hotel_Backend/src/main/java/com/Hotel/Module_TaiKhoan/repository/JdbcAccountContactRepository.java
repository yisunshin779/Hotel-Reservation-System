package com.Hotel.Module_TaiKhoan.repository;

import com.Hotel.config.SchemaCapabilities;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcAccountContactRepository implements AccountContactRepository {
    private final JdbcTemplate jdbc;
    private final SchemaCapabilities schema;
    public JdbcAccountContactRepository(JdbcTemplate jdbc,SchemaCapabilities schema) { this.jdbc=jdbc;this.schema=schema; }
    public boolean emailOccupied(UUID account,String email) {
        if(schema.hasAccountLinks()) {
            return Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM hotel.account WHERE email=? AND id<>?)
                        OR EXISTS(SELECT 1 FROM hotel.users u WHERE u.email=? AND NOT EXISTS(
                            SELECT 1 FROM hotel.account_user_links l WHERE l.user_id=u.id AND l.account_id=?))
                    """,Boolean.class,email,account,email,account));
        }
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM hotel.account WHERE email=? AND id<>?)
                    OR EXISTS(SELECT 1 FROM hotel.users WHERE email=?)
                """,Boolean.class,email,account,email));
    }
    public void synchronizeEmail(UUID account,String email) {
        if(!schema.hasAccountLinks()) return;
        jdbc.update("""
                UPDATE hotel.users u SET email=?,email_verified_at=clock_timestamp()
                FROM hotel.account_user_links l WHERE l.user_id=u.id AND l.account_id=?
                """,email,account);
        jdbc.update("""
                UPDATE hotel.customers c SET email=? FROM hotel.account_user_links l WHERE l.user_id=c.user_id AND l.account_id=?
                """,email,account);
    }
    public void audit(UUID account,String action,String beforeEmail,String afterEmail) {
        jdbc.update("""
                INSERT INTO hotel.account_audit_logs(actor_account_id,target_account_id,action,before_data,after_data,ip)
                VALUES(?,?,?,jsonb_build_object('email',?::text),jsonb_build_object('email',?::text),?::inet)
                """,account,account,action,beforeEmail,afterEmail,com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
    }
}
