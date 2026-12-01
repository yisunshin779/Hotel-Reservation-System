package com.Hotel.Module_GiaPhong.repository;

import com.Hotel.Module_GiaPhong.entity.*;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcPriceRuleRepository implements PriceRuleRepository {
    private final JdbcTemplate jdbc;
    public JdbcPriceRuleRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public PriceRoomType roomType(long id,boolean exclusive){
        return jdbc.query("SELECT id,name,base_price FROM hotel.room_types WHERE id=? AND deleted_at IS NULL "+(exclusive?"FOR UPDATE":"FOR SHARE"),
            (rs,row)->new PriceRoomType(rs.getLong("id"),rs.getString("name"),rs.getBigDecimal("base_price")),id).stream().findFirst()
            .orElseThrow(()->new PriceManagementException(404,"ROOM_TYPE_NOT_FOUND","Không tìm thấy loại phòng.",Map.of(),List.of()));
    }
    private SeasonalPriceRule map(ResultSet rs,int row)throws SQLException{
        long previous=rs.getLong("replaces_rule_id");Long replaces=rs.wasNull()?null:previous;
        var status=rs.getBoolean("active")?SeasonalPriceRule.RuleStatus.ACTIVE:
            rs.getTimestamp("expired_at")!=null?SeasonalPriceRule.RuleStatus.EXPIRED:SeasonalPriceRule.RuleStatus.INACTIVE;
        return new SeasonalPriceRule(rs.getLong("id"),rs.getLong("room_type_id"),
            new PriceRuleData(rs.getString("name"),rs.getDate("starts_on").toLocalDate(),rs.getDate("ends_on").toLocalDate(),rs.getBigDecimal("nightly_price"),rs.getInt("priority")),
            status,replaces,rs.getLong("version"));
    }
    public List<SeasonalPriceRule> list(long roomType){return jdbc.query("SELECT * FROM hotel.pricing_rules WHERE room_type_id=? ORDER BY starts_on,priority DESC,id",this::map,roomType);}
    public SeasonalPriceRule find(long roomType,long id,boolean lock){
        return jdbc.query("SELECT * FROM hotel.pricing_rules WHERE room_type_id=? AND id=?"+(lock?" FOR UPDATE":""),this::map,roomType,id).stream().findFirst()
            .orElseThrow(()->new PriceManagementException(404,"PRICE_RULE_NOT_FOUND","Không tìm thấy quy tắc trong loại phòng đã chọn.",Map.of(),List.of()));
    }
    private String snapshot(long id){return jdbc.queryForObject("SELECT to_jsonb(p)::text FROM hotel.pricing_rules p WHERE id=?",String.class,id);}
    private void audit(long id,Long actor,String ip,String action,String before,String after){
        jdbc.update("INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip) VALUES(?,?,'pricing_rules',?,?::jsonb,?::jsonb,?::inet)",actor,action,id,before,after,ip);
    }
    public SeasonalPriceRule create(long roomType,PriceRuleData d,Long previous,long actor,String ip){
        long id=jdbc.queryForObject("INSERT INTO hotel.pricing_rules(room_type_id,name,starts_on,ends_on,nightly_price,priority,replaces_rule_id) VALUES(?,?,?,?,?,?,?) RETURNING id",
            Long.class,roomType,d.name(),d.startsOn(),d.endsOn(),d.nightlyPrice(),d.priority(),previous);
        audit(id,actor,ip,"SEASONAL_PRICE_CREATED",null,snapshot(id));return find(roomType,id,false);
    }
    public SeasonalPriceRule stop(SeasonalPriceRule before,long actor,String ip){
        retire(before,actor,ip,"SEASONAL_PRICE_STOPPED");return find(before.roomTypeId(),before.id(),false);
    }
    private void retire(SeasonalPriceRule before,long actor,String ip,String action){
        String old=snapshot(before.id());jdbc.update("UPDATE hotel.pricing_rules SET active=false,version=version+1 WHERE id=?",before.id());
        audit(before.id(),actor,ip,action,old,snapshot(before.id()));
    }
    public void retireForReplacement(SeasonalPriceRule before,long actor,String ip){retire(before,actor,ip,"SEASONAL_PRICE_REPLACED");}
    public List<SeasonalPriceRule> lockDue(int limit){
        return jdbc.query("""
            SELECT p.* FROM hotel.pricing_rules p JOIN hotel.room_types rt ON rt.id=p.room_type_id JOIN hotel.branches b ON b.id=rt.branch_id
            WHERE p.active AND p.ends_on<(clock_timestamp() AT TIME ZONE b.timezone)::date
            ORDER BY p.id LIMIT ? FOR UPDATE OF p SKIP LOCKED
            """,this::map,limit);
    }
    public void expire(SeasonalPriceRule before){
        String old=snapshot(before.id());
        jdbc.update("UPDATE hotel.pricing_rules SET active=false,expired_at=clock_timestamp(),version=version+1 WHERE id=?",before.id());
        audit(before.id(),null,null,"SEASONAL_PRICE_EXPIRED",old,snapshot(before.id()));
    }
}
