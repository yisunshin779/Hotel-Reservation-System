package com.Hotel.Module_CheckInCheckOut.repository;

import com.Hotel.Module_CheckInCheckOut.entity.ServiceUsage;
import com.Hotel.Module_CheckInCheckOut.entity.StayException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcServiceUsageRepository implements ServiceUsageRepository {
    private final JdbcTemplate jdbc;
    public JdbcServiceUsageRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private Offering offering(ResultSet rs, int row) throws SQLException {
        return new Offering(rs.getLong("id"), rs.getString("name"), rs.getString("category"),
                rs.getString("unit"), rs.getBigDecimal("current_price"));
    }
    public List<Offering> catalogue(long branch) {
        return jdbc.query("SELECT * FROM hotel.services WHERE branch_id=? AND active AND deleted_at IS NULL ORDER BY category,name,id",
                this::offering, branch);
    }
    public Offering lockOffering(long branch, long service) {
        return jdbc.query("SELECT * FROM hotel.services WHERE branch_id=? AND id=? AND active AND deleted_at IS NULL FOR SHARE",
                this::offering, branch, service).stream().findFirst()
                .orElseThrow(() -> new StayException(404,"SERVICE_UNAVAILABLE","Dịch vụ không được cung cấp tại chi nhánh."));
    }
    private static final String SELECT = """
            SELECT u.*,s.name AS service_name FROM hotel.service_usages u
            JOIN hotel.services s ON s.id=u.service_id WHERE u.reservation_id=?
            """;
    private ServiceUsage view(ResultSet rs, int row) throws SQLException {
        var voided = rs.getTimestamp("voided_at");
        return new ServiceUsage(rs.getLong("id"), rs.getLong("reservation_id"), rs.getLong("service_id"),
                rs.getString("service_name"), rs.getInt("quantity"), rs.getBigDecimal("unit_price"),
                rs.getTimestamp("used_at").toInstant(),rs.getString("note"),
                voided == null ? null : voided.toInstant(),rs.getString("void_reason"));
    }
    public List<ServiceUsage> list(long reservation) {
        return jdbc.query(SELECT + " ORDER BY u.used_at,u.id", this::view, reservation);
    }
    public ServiceUsage usage(long reservation, long usage) {
        return jdbc.query(SELECT + " AND u.id=?", this::view,reservation,usage).stream().findFirst()
                .orElseThrow(() -> new StayException(404,"SERVICE_USAGE_NOT_FOUND","Không tìm thấy khoản dịch vụ của đơn."));
    }
    public long add(long reservation, long service, int quantity, BigDecimal price, Instant usedAt, String note, long actor) {
        return jdbc.queryForObject("""
                INSERT INTO hotel.service_usages(reservation_id,service_id,quantity,unit_price,used_at,note,recorded_by)
                VALUES(?,?,?,?,?,?,?) RETURNING id
                """,Long.class,reservation,service,quantity,price,Timestamp.from(usedAt),note,actor);
    }
    public void edit(long usage,int quantity,Instant usedAt,String note) {
        jdbc.update("UPDATE hotel.service_usages SET quantity=?,used_at=?,note=? WHERE id=?",
                quantity,Timestamp.from(usedAt),note,usage);
    }
    public void voidUsage(long usage,String reason,Instant now) {
        jdbc.update("UPDATE hotel.service_usages SET voided_at=?,void_reason=? WHERE id=?",Timestamp.from(now),reason,usage);
    }
    public void audit(long actor,long usage,String action,String reason,ServiceUsage before,ServiceUsage after) {
        jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
                VALUES(?,?,'service_usages',?,
                    CASE WHEN ?::integer IS NULL THEN NULL ELSE jsonb_build_object('quantity',?::integer,'unitPrice',?::numeric,'usedAt',?::text,'note',?::text) END,
                    jsonb_build_object('quantity',?::integer,'unitPrice',?::numeric,'usedAt',?::text,'note',?::text,'reason',?::text,'voided',?::boolean),?::inet)
                """,actor,action,usage,before==null?null:before.quantity(),before==null?null:before.quantity(),
                before==null?null:before.unitPrice(),before==null?null:before.usedAt().toString(),before==null?null:before.note(),
                after.quantity(),after.unitPrice(),after.usedAt().toString(),after.note(),reason,after.voidedAt()!=null,com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
    }
}
