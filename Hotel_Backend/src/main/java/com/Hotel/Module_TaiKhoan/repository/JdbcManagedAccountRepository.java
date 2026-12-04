package com.Hotel.Module_TaiKhoan.repository;

import com.Hotel.Module_TaiKhoan.entity.ManagedAccount;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcManagedAccountRepository implements ManagedAccountRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public JdbcManagedAccountRepository(JdbcTemplate jdbc){this.jdbc=new NamedParameterJdbcTemplate(jdbc);}
    private static Long number(ResultSet rs,String name)throws SQLException{var value=rs.getObject(name);return value==null?null:((Number)value).longValue();}
    public List<ManagedAccount> find(String role,String status,Long branch){
        var params=new MapSqlParameterSource();var where=new StringBuilder(" WHERE true");
        if(role!=null){where.append(" AND effective_role=:role");params.addValue("role",role);}
        if(status!=null){where.append(" AND trang_thai=:status");params.addValue("status",status);}
        if(branch!=null){where.append(" AND branch_id=:branch");params.addValue("branch",branch);}
        return jdbc.query("""
            SELECT * FROM (
              SELECT a.id,a.ho_ten,a.email,a.so_dien_thoai,a.vai_tro,a.trang_thai,u.id AS user_id,u.branch_id,b.name AS branch_name,
                u.active AS staff_active,u.locked_until,
                coalesce(role.code,CASE a.vai_tro WHEN 'ROLE_USER' THEN 'GUEST' ELSE regexp_replace(a.vai_tro,'^ROLE_','') END) AS effective_role
              FROM hotel.account a LEFT JOIN hotel.account_user_links l ON l.account_id=a.id
              LEFT JOIN hotel.users u ON u.id=l.user_id LEFT JOIN hotel.roles role ON role.id=u.role_id
              LEFT JOIN hotel.branches b ON b.id=u.branch_id
            ) accounts
            """+where+" ORDER BY lower(ho_ten),email,id",params,(rs,row)->{
                var locked=rs.getTimestamp("locked_until");
                return new ManagedAccount(rs.getObject("id",UUID.class),rs.getString("ho_ten"),rs.getString("email"),rs.getString("so_dien_thoai"),
                    rs.getString("vai_tro"),rs.getString("effective_role"),rs.getString("trang_thai"),number(rs,"user_id"),number(rs,"branch_id"),rs.getString("branch_name"),
                    rs.getObject("staff_active",Boolean.class),locked==null?null:locked.toInstant());
            });
    }
}
