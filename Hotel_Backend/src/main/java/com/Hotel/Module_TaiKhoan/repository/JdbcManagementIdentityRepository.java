package com.Hotel.Module_TaiKhoan.repository;

import com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcManagementIdentityRepository implements ManagementIdentityRepository {
    private final JdbcTemplate jdbc;
    private final com.Hotel.config.SchemaCapabilities schema;
    public JdbcManagementIdentityRepository(JdbcTemplate jdbc,com.Hotel.config.SchemaCapabilities schema){this.jdbc=jdbc;this.schema=schema;}
    public long requireAdmin(String email,UUID account,Integer version){
        checkSession(email,account,version,"ADMIN_ACCESS_REVOKED");
        return jdbc.query("""
                SELECT u.id FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id
                WHERE u.email=? AND r.code='ADMIN' AND u.active AND u.deleted_at IS NULL
                    AND (u.locked_until IS NULL OR u.locked_until<=clock_timestamp()) FOR SHARE OF u
                """,(rs,row)->rs.getLong(1),email).stream().findFirst()
                .orElseThrow(()->new AccountAccessDeniedException("FORBIDDEN","Chỉ Admin chuỗi được thực hiện thao tác này."));
    }
    public Operator requireMaintenanceOperator(String email,UUID account,Integer version){
        return requireBranchOperator(email,account,version,"MAINTENANCE_ACCESS_REVOKED");
    }
    public Operator requireReservationOperator(String email,UUID account,Integer version){
        return requireBranchOperator(email,account,version,"RESERVATION_ACCESS_REVOKED");
    }
    public Operator requireRoomCatalogueOperator(String email,UUID account,Integer version){
        checkSession(email,account,version,"ROOM_CATALOGUE_ACCESS_REVOKED");
        return jdbc.query("""
            SELECT u.id,u.branch_id,r.code FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id
            LEFT JOIN hotel.branches b ON b.id=u.branch_id
            WHERE u.email=? AND u.active AND u.deleted_at IS NULL
              AND (u.locked_until IS NULL OR u.locked_until<=clock_timestamp())
              AND (r.code='ADMIN' OR (r.code='MANAGER' AND b.active AND b.deleted_at IS NULL)) FOR SHARE OF u
            """,(rs,row)->new Operator(rs.getLong("id"),(Long)rs.getObject("branch_id"),rs.getString("code")),email)
            .stream().findFirst().orElseThrow(()->new AccountAccessDeniedException("FORBIDDEN","Room management requires chain Admin or the branch Manager."));
    }
    private Operator requireBranchOperator(String email,UUID account,Integer version,String code){
        checkSession(email,account,version,code);
        return jdbc.query("""
                SELECT u.id,u.branch_id,r.code FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id
                LEFT JOIN hotel.branches b ON b.id=u.branch_id
                WHERE u.email=? AND u.active AND u.deleted_at IS NULL
                  AND (u.locked_until IS NULL OR u.locked_until<=clock_timestamp())
                  AND (r.code='ADMIN' OR (r.code='RECEPTIONIST' AND b.active AND b.deleted_at IS NULL))
                FOR SHARE OF u
                """,(rs,row)->new Operator(rs.getLong("id"),(Long)rs.getObject("branch_id"),rs.getString("code")),email).stream().findFirst()
                .orElseThrow(()->new AccountAccessDeniedException("FORBIDDEN","Cần quyền Admin hoặc lễ tân của chi nhánh hoạt động."));
    }
    private void checkSession(String email,UUID account,Integer version,String code){
        if(!schema.hasAccountLinks()){
            if(account!=null)throw new AccountAccessDeniedException(code,"Session identity is unavailable.");
            return;
        }
        var accounts=jdbc.query("""
                SELECT a.id,a.trang_thai,a.token_version FROM hotel.account a
                JOIN hotel.account_user_links l ON l.account_id=a.id JOIN hotel.users u ON u.id=l.user_id
                WHERE u.email=? ORDER BY a.id FOR SHARE OF a
                """,(rs,row)->("DA_KICH_HOAT".equals(rs.getString("trang_thai"))
                        && (account==null || (account.equals(rs.getObject("id")) && rs.getInt("token_version")== (version==null?0:version)))),email);
        if((account!=null && accounts.isEmpty()) || accounts.stream().anyMatch(valid->!valid))
            throw new AccountAccessDeniedException(code,"Phiên hoặc quyền thao tác không còn hiệu lực.");
    }
    public Operator requireRoomOperator(String email,UUID account,Integer version){
        checkSession(email,account,version,"ROOM_ACCESS_REVOKED");
        return jdbc.query("""
            SELECT u.id,u.branch_id,r.code FROM hotel.users u JOIN hotel.roles r ON r.id=u.role_id
            JOIN hotel.branches b ON b.id=u.branch_id
            WHERE u.email=? AND u.active AND u.deleted_at IS NULL
              AND (u.locked_until IS NULL OR u.locked_until<=clock_timestamp())
              AND r.code IN ('HOUSEKEEPING','RECEPTIONIST') AND b.active AND b.deleted_at IS NULL
            FOR SHARE OF u,b
            """,(rs,row)->new Operator(rs.getLong("id"),rs.getLong("branch_id"),rs.getString("code")),email)
            .stream().findFirst().orElseThrow(()->new AccountAccessDeniedException("FORBIDDEN","Active branch staff access is required."));
    }
}
