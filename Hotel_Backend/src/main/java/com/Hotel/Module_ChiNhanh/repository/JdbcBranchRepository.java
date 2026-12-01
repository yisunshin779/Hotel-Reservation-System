package com.Hotel.Module_ChiNhanh.repository;

import com.Hotel.Module_ChiNhanh.entity.Branch;
import com.Hotel.Module_DatPhong.entity.BookingReadException;
import java.sql.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcBranchRepository implements BranchRepository {
    private final JdbcTemplate jdbc;
    public JdbcBranchRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private static final String SELECT="SELECT b.*,(SELECT count(*) FROM hotel.rooms r WHERE r.branch_id=b.id AND r.deleted_at IS NULL) AS room_count FROM hotel.branches b ";
    private Branch map(ResultSet rs,int row)throws SQLException{return new Branch(rs.getLong("id"),rs.getString("name"),rs.getString("address"),rs.getString("city"),rs.getString("phone"),
            rs.getTime("checkin_time").toLocalTime(),rs.getTime("checkout_time").toLocalTime(),rs.getString("timezone"),rs.getBoolean("active"),rs.getLong("room_count"),rs.getLong("version"));}
    public List<Branch> list(){return jdbc.query(SELECT+"WHERE b.deleted_at IS NULL ORDER BY b.name,b.id",this::map);}
    public Branch find(long id,boolean lock){return jdbc.query(SELECT+"WHERE b.id=? AND b.deleted_at IS NULL"+(lock?" FOR UPDATE OF b":""),this::map,id).stream().findFirst()
            .orElseThrow(()->new BookingReadException(404,"BRANCH_NOT_FOUND","Không tìm thấy chi nhánh."));}
    private void audit(Long id,long actor,String action,String before){
        jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
                SELECT ?,?,'branches',id,?::jsonb,to_jsonb(b),?::inet FROM hotel.branches b WHERE id=?
                """,actor,action,before,com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress(),id);
    }
    public Branch create(Information i,long actor){
        long id=jdbc.queryForObject("INSERT INTO hotel.branches(name,address,city,phone,checkin_time,checkout_time) VALUES(?,?,?,?,?,?) RETURNING id",Long.class,
                i.name(),i.address(),i.city(),i.phone(),i.checkinTime(),i.checkoutTime());
        audit(id,actor,"BRANCH_CREATED",null);return find(id,false);
    }
    public Branch update(Branch before,Information i,long actor){
        String snapshot=jdbc.queryForObject("SELECT to_jsonb(b)::text FROM hotel.branches b WHERE id=?",String.class,before.id());
        jdbc.update("UPDATE hotel.branches SET name=?,address=?,city=?,phone=?,checkin_time=?,checkout_time=?,version=version+1 WHERE id=?",
                i.name(),i.address(),i.city(),i.phone(),i.checkinTime(),i.checkoutTime(),before.id());
        audit(before.id(),actor,"BRANCH_UPDATED",snapshot);return find(before.id(),false);
    }
}
