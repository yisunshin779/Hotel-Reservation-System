package com.Hotel.Module_KhuyenMai.repository;

import com.Hotel.Module_KhuyenMai.entity.*;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcPromotionManagementRepository implements PromotionManagementRepository {
    private static final String SELECT="""
        SELECT p.*,
          (SELECT count(*) FROM hotel.promotion_usages u WHERE u.promotion_id=p.id AND u.reversed_at IS NULL) AS uses,
          (SELECT count(*) FROM hotel.promotion_usages u WHERE u.promotion_id=p.id) AS historical_uses
        FROM hotel.promotions p
        """;
    private final JdbcTemplate jdbc;
    public JdbcPromotionManagementRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private Integer integer(ResultSet rs,String column)throws SQLException{int n=rs.getInt(column);return rs.wasNull()?null:n;}
    private Promotion map(ResultSet rs,int row)throws SQLException{
        long id=rs.getLong("id");
        var condition=new PromotionCondition(rs.getBigDecimal("min_order"),rs.getInt("min_nights"),
            Set.copyOf(jdbc.queryForList("SELECT room_type_id FROM hotel.promotion_room_types WHERE promotion_id=?",Long.class,id)),rs.getString("customer_scope"));
        var data=new PromotionData(rs.getString("code"),rs.getString("name"),PromotionData.DiscountType.valueOf(rs.getString("kind")),
            rs.getBigDecimal("amount"),rs.getBigDecimal("max_discount"),rs.getTimestamp("starts_at").toInstant(),rs.getTimestamp("ends_at").toInstant(),
            integer(rs,"max_uses"),integer(rs,"per_customer_limit"),condition);
        return new Promotion(id,data,rs.getBoolean("active")?Promotion.Status.ACTIVE:Promotion.Status.SUSPENDED,
            rs.getLong("uses"),rs.getLong("historical_uses"),rs.getLong("version"));
    }
    public List<Promotion> list(){return jdbc.query(SELECT+" ORDER BY p.code,p.id",this::map);}
    public Promotion find(long id,boolean lock){
        if(lock)jdbc.query("SELECT id FROM hotel.promotions WHERE id=? FOR UPDATE",rs->{},id);
        return jdbc.query(SELECT+" WHERE p.id=?",this::map,id).stream().findFirst()
            .orElseThrow(()->new PromotionManagementException(404,"PROMOTION_NOT_FOUND","Không tìm thấy mã khuyến mãi.",Map.of()));
    }
    public void requireRoomTypes(Set<Long> ids){
        for(long id:new TreeSet<>(ids)){
            if(jdbc.query("SELECT id FROM hotel.room_types WHERE id=? AND deleted_at IS NULL FOR SHARE",(rs,row)->rs.getLong(1),id).isEmpty())
                throw new PromotionManagementException(400,"INVALID_PROMOTION","Loại phòng áp dụng không tồn tại.",Map.of("condition.roomTypeIds","Loại phòng không tồn tại: "+id));
        }
    }
    private void scope(long id,Set<Long> rooms){
        jdbc.update("DELETE FROM hotel.promotion_room_types WHERE promotion_id=?",id);
        for(long room:new TreeSet<>(rooms))jdbc.update("INSERT INTO hotel.promotion_room_types(promotion_id,room_type_id) VALUES(?,?)",id,room);
    }
    private String snapshot(long id){return jdbc.queryForObject("""
        SELECT jsonb_build_object('promotion',to_jsonb(p),'roomTypeIds',
          coalesce((SELECT jsonb_agg(room_type_id ORDER BY room_type_id) FROM hotel.promotion_room_types WHERE promotion_id=p.id),'[]'::jsonb))::text
        FROM hotel.promotions p WHERE p.id=?
        """,String.class,id);}
    private void audit(long id,long actor,String action,String before,String after,String ip){
        jdbc.update("INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip) VALUES(?,?,'promotions',?,?::jsonb,?::jsonb,?::inet)",actor,action,id,before,after,ip);
    }
    public Promotion create(PromotionData d,long actor,String ip){
        long id=jdbc.queryForObject("""
            INSERT INTO hotel.promotions(code,name,kind,amount,max_discount,min_order,min_nights,starts_at,ends_at,max_uses,per_customer_limit,customer_scope,active)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,true) RETURNING id
            """,Long.class,d.code(),d.name(),d.kind().name(),d.amount(),d.maxDiscount(),d.condition().minOrder(),d.condition().minNights(),
            Timestamp.from(d.startsAt()),Timestamp.from(d.endsAt()),d.maxUses(),d.perCustomerLimit(),d.condition().customerScope());
        scope(id,d.condition().roomTypeIds());audit(id,actor,"PROMOTION_CREATED",null,snapshot(id),ip);return find(id,false);
    }
    public Promotion update(Promotion before,PromotionData d,long actor,String ip){
        String old=snapshot(before.id());
        if(before.isUsed()){
            jdbc.update("UPDATE hotel.promotions SET starts_at=?,ends_at=?,max_uses=?,version=version+1 WHERE id=?",
                Timestamp.from(d.startsAt()),Timestamp.from(d.endsAt()),d.maxUses(),before.id());
        }else{
            jdbc.update("""
                UPDATE hotel.promotions SET code=?,name=?,kind=?,amount=?,max_discount=?,min_order=?,min_nights=?,starts_at=?,ends_at=?,max_uses=?,per_customer_limit=?,customer_scope=?,version=version+1 WHERE id=?
                """,d.code(),d.name(),d.kind().name(),d.amount(),d.maxDiscount(),d.condition().minOrder(),d.condition().minNights(),Timestamp.from(d.startsAt()),Timestamp.from(d.endsAt()),d.maxUses(),d.perCustomerLimit(),d.condition().customerScope(),before.id());
            if(!before.data().condition().roomTypeIds().equals(d.condition().roomTypeIds()))scope(before.id(),d.condition().roomTypeIds());
        }
        audit(before.id(),actor,"PROMOTION_UPDATED",old,snapshot(before.id()),ip);return find(before.id(),false);
    }
    public Promotion status(Promotion before,Promotion.Status status,long actor,String ip){
        String old=snapshot(before.id());jdbc.update("UPDATE hotel.promotions SET active=?,version=version+1 WHERE id=?",status==Promotion.Status.ACTIVE,before.id());
        audit(before.id(),actor,"PROMOTION_STATUS_CHANGED",old,snapshot(before.id()),ip);return find(before.id(),false);
    }
    public void delete(Promotion before,long actor,String ip){
        String old=snapshot(before.id());jdbc.update("DELETE FROM hotel.promotion_room_types WHERE promotion_id=?",before.id());
        jdbc.update("DELETE FROM hotel.promotions WHERE id=?",before.id());audit(before.id(),actor,"PROMOTION_DELETED",old,null,ip);
    }
}
