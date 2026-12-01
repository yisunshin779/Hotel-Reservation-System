package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcGuestReservationRepository implements GuestReservationRepository {
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final JdbcReservationDetailReader details;
    public JdbcGuestReservationRepository(JdbcTemplate jdbc,JdbcReservationDetailReader details){this.jdbc=jdbc;this.named=new NamedParameterJdbcTemplate(jdbc);this.details=details;}
    public Instant now(){return jdbc.queryForObject("SELECT clock_timestamp()",java.sql.Timestamp.class).toInstant();}
    static Instant instant(ResultSet rs,String field) throws SQLException {
        var value=rs.getTimestamp(field);return value==null?null:value.toInstant();
    }
    public Optional<Long> customer(UUID account,int version) {
        return jdbc.query("""
                SELECT c.id FROM hotel.account a JOIN hotel.account_user_links l ON l.account_id=a.id
                JOIN hotel.users u ON u.id=l.user_id JOIN hotel.customers c ON c.user_id=u.id
                WHERE a.id=? AND a.token_version=? AND a.trang_thai='DA_KICH_HOAT'
                    AND u.active AND u.deleted_at IS NULL AND c.deleted_at IS NULL
                    AND (u.locked_until IS NULL OR u.locked_until<=now())
                """,(rs,row)->rs.getLong(1),account,version).stream().findFirst();
    }
    static final String FROM=" FROM hotel.reservations r JOIN hotel.branches b ON b.id=r.branch_id ";
    static final String SELECT="""
            SELECT r.*,b.name AS branch_name,
                coalesce((SELECT sum(amount) FROM hotel.payments WHERE reservation_id=r.id AND status='PAID'),0) AS paid,
                coalesce((SELECT sum(amount) FROM hotel.refunds WHERE reservation_id=r.id AND status='DONE'),0) AS refunded
            """+FROM;
    static ReservationView summary(ResultSet rs,int row) throws SQLException {
        return new ReservationView(rs.getLong("id"),rs.getString("code"),rs.getLong("branch_id"),rs.getString("branch_name"),
                rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),rs.getString("status"),
                rs.getInt("guest_count"),rs.getBigDecimal("quoted_total"),rs.getBigDecimal("paid"),rs.getBigDecimal("refunded"),
                instant(rs,"hold_expires_at"),instant(rs,"created_at"));
    }
    public ReservationView.Page history(long customer,ReservationView.Filter filter) {
        var parameters=new MapSqlParameterSource("customer",customer);
        var where=new StringBuilder(" WHERE r.customer_id=:customer");
        if(filter.status()!=null){where.append(" AND r.status::text=:status");parameters.addValue("status",filter.status());}
        if(filter.from()!=null){where.append(" AND r.check_in>=:from");parameters.addValue("from",filter.from());}
        if(filter.to()!=null){where.append(" AND r.check_in<=:to");parameters.addValue("to",filter.to());}
        if(filter.keyword()!=null && !filter.keyword().isBlank()){
            where.append(" AND strpos(lower(r.code),lower(:keyword))>0");parameters.addValue("keyword",filter.keyword().trim());
        }
        long total=named.queryForObject("SELECT count(*)"+FROM+where,parameters,Long.class);
        parameters.addValue("offset",((long)filter.page()-1)*10);
        var items=named.query(SELECT+where+" ORDER BY r.created_at DESC,r.id DESC LIMIT 10 OFFSET :offset",parameters,JdbcGuestReservationRepository::summary);
        return new ReservationView.Page(items,filter.page(),10,total);
    }
    public ReservationView.Detail detail(long customer,String code) {
        // Ownership is part of the query itself: neither child records nor personal information are
        // loaded until the parent has been found within this customer's data.
        var reservation=jdbc.query(SELECT+" WHERE r.customer_id=? AND r.code=?",JdbcGuestReservationRepository::summary,customer,code).stream().findFirst()
                .orElseThrow(()->new BookingReadException(404,"RESERVATION_NOT_FOUND","Không tìm thấy đơn đặt phòng của bạn."));
        return details.read(reservation);
    }
    public Optional<ReviewAction> reviewAction(long reservationId){
        return jdbc.query("""
            SELECT v.created_at,(clock_timestamp() AT TIME ZONE b.timezone)::date AS branch_today
            FROM hotel.reservations r JOIN hotel.branches b ON b.id=r.branch_id
            LEFT JOIN hotel.reviews v ON v.reservation_id=r.id WHERE r.id=?
            """,(rs,row)->new ReviewAction(instant(rs,"created_at"),rs.getDate("branch_today").toLocalDate()),reservationId)
            .stream().findFirst();
    }
    public boolean closedInvoice(long reservationId){
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM hotel.invoices WHERE reservation_id=? AND status='CLOSED')",Boolean.class,reservationId));
    }
}
