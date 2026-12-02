package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.PromotionQuote;
import java.util.HashSet;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads policy and current usage; preview never consumes a usage. */
@Repository
public class JdbcPromotionRepository implements PromotionRepository {
    private final JdbcTemplate jdbc;
    public JdbcPromotionRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public java.time.LocalDate today(long branch){
        return jdbc.query("SELECT (clock_timestamp() AT TIME ZONE timezone)::date FROM hotel.branches WHERE id=? AND active AND deleted_at IS NULL",
                (rs,row)->rs.getDate(1).toLocalDate(),branch).stream().findFirst()
                .orElseThrow(()->new com.Hotel.Module_DatPhong.entity.BookingReadException(404,"BRANCH_NOT_FOUND","Chi nhánh không còn hoạt động."));
    }
    public Optional<PromotionQuote.Policy> find(String code,long customer,boolean lock) {
        if(lock)jdbc.query("SELECT id FROM hotel.promotions WHERE code=? FOR UPDATE",rs->{},code);
        return jdbc.query("""
                SELECT p.*,
                    (SELECT count(*) FROM hotel.promotion_usages u WHERE u.promotion_id=p.id AND u.reversed_at IS NULL) AS uses,
                    (SELECT count(*) FROM hotel.promotion_usages u WHERE u.promotion_id=p.id AND u.customer_id=? AND u.reversed_at IS NULL) AS customer_uses,
                    (SELECT count(*) FROM hotel.reservations r WHERE r.customer_id=? AND r.status='CHECKED_OUT') AS completed_stays,
                    coalesce((SELECT c.vip FROM hotel.customers c WHERE c.id=?),false) AS customer_vip
                FROM hotel.promotions p WHERE p.code=?
                """,(rs,row)->{
                    String scope=rs.getString("customer_scope");long completed=rs.getLong("completed_stays");boolean vip=rs.getBoolean("customer_vip");
                    boolean eligible=switch(scope){case "ALL_CUSTOMERS"->true;case "FIRST_TIME_CUSTOMERS"->completed==0;case "RETURNING_CUSTOMERS"->completed>=1&&completed<=2;case "FREQUENT_CUSTOMERS"->completed>=3;case "VIP"->vip;default->false;};
                    return new PromotionQuote.Policy(rs.getLong("id"),rs.getString("code"),rs.getString("kind"),rs.getBigDecimal("amount"),
                        rs.getBigDecimal("max_discount"),rs.getBigDecimal("min_order"),rs.getInt("min_nights"),rs.getTimestamp("starts_at").toInstant(),
                        rs.getTimestamp("ends_at").toInstant(),rs.getObject("max_uses")==null?null:rs.getLong("max_uses"),
                        rs.getObject("per_customer_limit")==null?null:rs.getLong("per_customer_limit"),rs.getBoolean("active"),rs.getLong("uses"),
                        rs.getLong("customer_uses"),scope,eligible,new HashSet<>(jdbc.queryForList("SELECT room_type_id FROM hotel.promotion_room_types WHERE promotion_id=?",Long.class,rs.getLong("id"))));
                },customer,customer,customer,code).stream().findFirst();
    }
}
