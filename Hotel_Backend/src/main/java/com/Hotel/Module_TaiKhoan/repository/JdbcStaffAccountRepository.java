package com.Hotel.Module_TaiKhoan.repository;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.Hotel.Module_TaiKhoan.entity.StaffAccountDraft;
import com.Hotel.Module_TaiKhoan.exception.AccountConflictException;
import com.Hotel.Module_NhatKy.repository.AuditRequestMetadata;

@Repository
public class JdbcStaffAccountRepository implements StaffAccountRepository {
    private final JdbcTemplate jdbc;
    public JdbcStaffAccountRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void serializeAdministration(){jdbc.queryForList("SELECT pg_advisory_xact_lock(?)",ADMIN_CHANGE_LOCK);}
    public void auditPasswordLink(long actor,UUID actorAccount,UUID account){
        if(actorAccount!=null){
            jdbc.update("""
                INSERT INTO hotel.account_audit_logs(actor_account_id,target_account_id,action,after_data,ip)
                VALUES(?,?,'ACCOUNT_PASSWORD_LINK_REQUESTED',
                    jsonb_build_object('purpose','RESET_PASSWORD'),?::inet)
                """,actorAccount,account,AuditRequestMetadata.remoteAddress());
        }else{
            // Legacy Basic identifies hotel.users without an Account: retain that verified actor.
            jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,after_data,ip)
                VALUES(?,'ACCOUNT_PASSWORD_LINK_REQUESTED','account',
                    jsonb_build_object('accountId',?::text,'purpose','RESET_PASSWORD'),?::inet)
                """,actor,account.toString(),AuditRequestMetadata.remoteAddress());
        }
    }
    public void requireAvailableEmail(String email){
        jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?,7202))",email);
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM hotel.account WHERE lower(email)=lower(?)
                UNION ALL SELECT 1 FROM hotel.users WHERE lower(email)=lower(?))
            """,Boolean.class,email,email)))
            throw new AccountConflictException("EMAIL_ALREADY_USED","Email is already in use.");
    }
    public long createLinkedUser(UUID account,StaffAccountDraft d,String hash){
        if(d.branchId()!=null && jdbc.query("""
            SELECT id FROM hotel.branches WHERE id=? AND active AND deleted_at IS NULL FOR SHARE
            """,(rs,row)->rs.getLong(1),d.branchId()).isEmpty())
            throw new com.Hotel.Module_TaiKhoan.entity.StaffAccountException("branchId","An active branch is required.");
        var roles=jdbc.query("SELECT id FROM hotel.roles WHERE code=? FOR SHARE",(rs,row)->rs.getLong(1),d.role());
        if(roles.isEmpty())throw new AccountConflictException("STAFF_ROLE_NOT_CONFIGURED","Required staff role is not configured.");
        Long user=jdbc.queryForObject("""
            INSERT INTO hotel.users(email,full_name,phone,password_hash,role_id,branch_id,active)
            VALUES(?,?,?,?,?,?,true) RETURNING id
            """,Long.class,d.email(),d.fullName(),d.phone(),hash,roles.get(0),d.branchId());
        jdbc.update("INSERT INTO hotel.account_user_links(account_id,user_id) VALUES(?,?)",account,user);
        return user;
    }
    public void auditCreated(long actor,long user,UUID account,StaffAccountDraft d){
        jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,after_data,ip)
            VALUES(?,'STAFF_ACCOUNT_CREATED','users',?,jsonb_build_object('accountId',?::text,'role',?::text,'branchId',?::bigint),?::inet)
            """,actor,user,account.toString(),d.role(),d.branchId(),AuditRequestMetadata.remoteAddress());
    }
}
