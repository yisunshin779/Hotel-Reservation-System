package com.Hotel.Module_DatPhong.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.Hotel.common.HistoryPage;

@Service
public class BookingHistoryService {
    private final JdbcTemplate jdbc;
    public BookingHistoryService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Entry(long reservationId, String code, String branchName, String roomTypeName, int quantity,
                        LocalDate checkIn, LocalDate checkOut, Instant createdAt, String reservationStatus,
                        String paymentStatus, BigDecimal totalAmount, BigDecimal paidAmount,
                        BigDecimal refundAmount, BigDecimal remainingAmount, boolean canReview) {}
    private static final String HISTORY = """
        WITH owned AS (
          SELECT r.id,r.code,b.name AS branch_name,r.check_in,r.check_out,r.created_at,
            CASE WHEN (r.status='PENDING_PAYMENT' AND r.hold_expires_at<=clock_timestamp())
                 OR (r.status='CANCELLED' AND EXISTS (SELECT 1 FROM hotel.audit_logs timeout
                     WHERE timeout.entity_name='reservations' AND timeout.entity_id=r.id
                       AND timeout.action='CANCEL_RESERVATION' AND timeout.after_data->>'reason'='HOLD_TIMEOUT'))
                 THEN 'EXPIRED' ELSE r.status::text END AS reservation_status,
            coalesce(i.total,r.quoted_total) AS total_amount,
            coalesce(p.paid_amount,0) AS paid_amount, coalesce(f.refund_amount,0) AS refund_amount,
            coalesce(d.room_types,'') AS room_types,coalesce(d.quantity,0) AS quantity,
            (r.status='CHECKED_OUT' AND (clock_timestamp() AT TIME ZONE b.timezone)::date BETWEEN r.check_out AND r.check_out+30
             AND NOT EXISTS (SELECT 1 FROM hotel.reviews rv WHERE rv.reservation_id=r.id)) AS can_review
          FROM hotel.reservations r
          JOIN hotel.customers c ON c.id=r.customer_id AND c.deleted_at IS NULL
          JOIN hotel.users u ON u.id=c.user_id AND u.deleted_at IS NULL AND u.active
          JOIN hotel.account_user_links l ON l.user_id=u.id
          JOIN hotel.account a ON a.id=l.account_id AND a.trang_thai='DA_KICH_HOAT'
          JOIN hotel.branches b ON b.id=r.branch_id
          LEFT JOIN hotel.invoices i ON i.reservation_id=r.id AND i.status='CLOSED'
          LEFT JOIN LATERAL (SELECT string_agg(t.name || ' × ' || rd.quantity, ', ' ORDER BY t.id) AS room_types,
              sum(rd.quantity)::integer AS quantity FROM hotel.reservation_details rd
              JOIN hotel.room_types t ON t.id=rd.room_type_id WHERE rd.reservation_id=r.id) d ON true
          LEFT JOIN LATERAL (SELECT sum(amount) AS paid_amount FROM hotel.payments
              WHERE reservation_id=r.id AND status='PAID') p ON true
          LEFT JOIN LATERAL (SELECT sum(amount) AS refund_amount FROM hotel.refunds
              WHERE reservation_id=r.id AND status='DONE') f ON true
          WHERE a.id=?
        ), history AS (
          SELECT owned.*,CASE WHEN reservation_status IN ('CANCELLED','EXPIRED','NO_SHOW') AND paid_amount-refund_amount<=0 THEN 0 ELSE greatest(total_amount-paid_amount+refund_amount,0) END AS remaining_amount,
            CASE
              WHEN refund_amount>0 AND paid_amount-refund_amount<=0 THEN 'REFUNDED'
              WHEN reservation_status IN ('CANCELLED','EXPIRED','NO_SHOW') AND paid_amount=0 THEN 'NOT_DUE'
              WHEN paid_amount-refund_amount>=total_amount THEN 'PAID'
              WHEN paid_amount-refund_amount>0 THEN 'PARTIAL'
              WHEN reservation_status IN ('CANCELLED','EXPIRED','NO_SHOW') THEN 'NOT_DUE'
              WHEN reservation_status='PENDING_PAYMENT' THEN 'PENDING'
              ELSE 'UNPAID'
            END AS payment_status
          FROM owned
        )
        """;
    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public HistoryPage<Entry> mine(UUID account, int page, int size, String search, String payment, String status) {
        if (page<0 || size<1 || size>100) throw new IllegalArgumentException("Phân trang không hợp lệ.");
        if (!Set.of("ALL","PAID","PARTIAL","PENDING","UNPAID","REFUNDED","NOT_DUE").contains(payment)
            || !Set.of("ALL","PENDING_PAYMENT","CONFIRMED","CHECKED_IN","CHECKED_OUT","CANCELLED","EXPIRED","NO_SHOW").contains(status)) {
            throw new IllegalArgumentException("Bộ lọc trạng thái không hợp lệ.");
        }
        String term="%"+search.trim()+"%";
        String where=" FROM history WHERE (code ILIKE ? OR branch_name ILIKE ? OR room_types ILIKE ?)"
            +" AND (?='ALL' OR payment_status=?) AND (?='ALL' OR reservation_status=?)";
        Object[] args={account,term,term,term,payment,payment,status,status};
        long total=jdbc.queryForObject(HISTORY+"SELECT count(*)"+where,Long.class,args);
        var values=new java.util.ArrayList<Object>(java.util.Arrays.asList(args));
        values.add(size); values.add((long)page*size);
        var items=jdbc.query(HISTORY+"SELECT *"+where+" ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",
            (rs,n)->new Entry(rs.getLong("id"),rs.getString("code"),rs.getString("branch_name"),rs.getString("room_types"),
                rs.getInt("quantity"),rs.getDate("check_in").toLocalDate(),rs.getDate("check_out").toLocalDate(),
                rs.getTimestamp("created_at").toInstant(),rs.getString("reservation_status"),rs.getString("payment_status"),
                rs.getBigDecimal("total_amount"),rs.getBigDecimal("paid_amount"),rs.getBigDecimal("refund_amount"),
                rs.getBigDecimal("remaining_amount"),rs.getBoolean("can_review")),values.toArray());
        return new HistoryPage<>(items,total,page,size);
    }
}
