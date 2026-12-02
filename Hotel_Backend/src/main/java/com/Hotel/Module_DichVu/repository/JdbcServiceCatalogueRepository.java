package com.Hotel.Module_DichVu.repository;

import com.Hotel.Module_DichVu.entity.ServiceOffering;
import com.Hotel.Module_DatPhong.entity.BookingReadException;
import java.math.BigDecimal;
import java.sql.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcServiceCatalogueRepository implements ServiceCatalogueRepository {
    private final JdbcTemplate jdbc;
    public JdbcServiceCatalogueRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void requireBranch(long branch){if(jdbc.query("SELECT id FROM hotel.branches WHERE id=? AND deleted_at IS NULL FOR SHARE",(rs,row)->rs.getLong(1),branch).isEmpty())
        throw new BookingReadException(404,"BRANCH_NOT_FOUND","Chi nhánh không tồn tại.");}
    private ServiceOffering map(ResultSet rs,int row)throws SQLException{return new ServiceOffering(rs.getLong("id"),rs.getLong("branch_id"),rs.getString("name"),rs.getString("category"),rs.getString("service_group"),rs.getString("unit"),rs.getBigDecimal("current_price"),rs.getBoolean("active"),rs.getLong("version"));}
    public List<ServiceOffering> list(long branch,String category){return jdbc.query("SELECT * FROM hotel.services WHERE branch_id=? AND deleted_at IS NULL AND (?::text IS NULL OR service_group=?) ORDER BY service_group,category,name,id",this::map,branch,category,category);}
    public ServiceOffering find(long id,boolean lock){return jdbc.query("SELECT * FROM hotel.services WHERE id=? AND deleted_at IS NULL"+(lock?" FOR UPDATE":""),this::map,id).stream().findFirst()
        .orElseThrow(()->new BookingReadException(404,"SERVICE_NOT_FOUND","Không tìm thấy dịch vụ."));}
    private String snapshot(long id){return jdbc.queryForObject("SELECT to_jsonb(s)::text FROM hotel.services s WHERE id=?",String.class,id);}
    private void audit(long id,long actor,String action,String before,String after){jdbc.update("INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip) VALUES(?,?,'services',?,?::jsonb,?::jsonb,?::inet)",actor,action,id,before,after,com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());}
        public ServiceOffering create(long branch,String name,String category,String unit,BigDecimal price,long actor){
        long id=jdbc.queryForObject("INSERT INTO hotel.services(branch_id,name,category,service_group,unit,current_price) VALUES(?,?,?,?,?,?) RETURNING id",Long.class,branch,name,category,category,unit,price);
        audit(id,actor,"SERVICE_CREATED",null,snapshot(id));return find(id,false);
    }
    public ServiceOffering price(ServiceOffering before,BigDecimal price,long actor){String snapshot=snapshot(before.id());
        jdbc.update("UPDATE hotel.services SET current_price=?,version=version+1 WHERE id=?",price,before.id());
        audit(before.id(),actor,"SERVICE_PRICE_CHANGED",snapshot,snapshot(before.id()));return find(before.id(),false);
    }
    public ServiceOffering stop(ServiceOffering before,long actor){String snapshot=snapshot(before.id());
        jdbc.update("UPDATE hotel.services SET active=false,version=version+1 WHERE id=?",before.id());
        audit(before.id(),actor,"SERVICE_STOPPED",snapshot,snapshot(before.id()));return find(before.id(),false);
    }
    public boolean used(long id){return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM hotel.service_usages WHERE service_id=?)",Boolean.class,id));}
    public void delete(ServiceOffering before,long actor){String snapshot=snapshot(before.id());jdbc.update("DELETE FROM hotel.services WHERE id=?",before.id());audit(before.id(),actor,"SERVICE_DELETED",snapshot,null);}
}
