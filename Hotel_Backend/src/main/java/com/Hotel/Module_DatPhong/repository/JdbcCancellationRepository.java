package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcCancellationRepository implements CancellationRepository {
    private final JdbcTemplate jdbc;
    public JdbcCancellationRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public Instant now() { return jdbc.queryForObject("SELECT clock_timestamp()", java.sql.Timestamp.class).toInstant(); }
    public long lockCustomer(UUID account,int version) {
        return jdbc.query("""
                SELECT c.id FROM hotel.account a JOIN hotel.account_user_links l ON l.account_id=a.id
                JOIN hotel.users u ON u.id=l.user_id JOIN hotel.customers c ON c.user_id=u.id
                WHERE a.id=? AND a.token_version=? AND a.trang_thai='DA_KICH_HOAT'
                    AND u.active AND u.deleted_at IS NULL AND c.deleted_at IS NULL
                    AND (u.locked_until IS NULL OR u.locked_until<=clock_timestamp())
                FOR SHARE OF a,l,u,c
                """,(rs,row)->rs.getLong(1),account,version).stream().findFirst()
                .orElseThrow(()->new BookingReadException(403,"CUSTOMER_PROFILE_REQUIRED","Phiên hoặc hồ sơ khách hàng không còn hợp lệ."));
    }
    public long customerActor(long customer) {
        return jdbc.queryForObject("SELECT user_id FROM hotel.customers WHERE id=?",Long.class,customer);
    }
    public Context lockOwned(long customer,String code) {
        if(jdbc.query("SELECT id FROM hotel.reservations WHERE customer_id=? AND code=? FOR UPDATE",
                (rs,row)->rs.getLong(1),customer,code).isEmpty())
            throw new BookingReadException(404,"RESERVATION_NOT_FOUND","Không tìm thấy đơn đặt phòng của bạn.");
        return owned(customer,code);
    }
    public Context owned(long customer, String code) {
        var parent = jdbc.query("""
                SELECT r.id,r.code,r.status,r.quoted_total,
                    (r.check_in+b.checkin_time) AT TIME ZONE b.timezone AS checkin_at,
                    coalesce((SELECT sum(amount) FROM hotel.payments WHERE reservation_id=r.id AND status='PAID'),0) AS paid,
                    coalesce((SELECT sum(amount) FROM hotel.refunds WHERE reservation_id=r.id AND status='DONE'),0) AS refunded,
                    coalesce((SELECT sum(amount) FROM hotel.refunds WHERE reservation_id=r.id AND status='PENDING'),0) AS pending
                FROM hotel.reservations r JOIN hotel.branches b ON b.id=r.branch_id
                WHERE r.customer_id=? AND r.code=?
                """, (rs,row) -> new Context(rs.getLong("id"),rs.getString("code"),rs.getString("status"),
                        rs.getTimestamp("checkin_at").toInstant(),rs.getBigDecimal("quoted_total"),rs.getBigDecimal("paid"),
                        rs.getBigDecimal("refunded"),rs.getBigDecimal("pending"),java.util.List.of()), customer,code)
                .stream().findFirst().orElseThrow(() -> new BookingReadException(404,"RESERVATION_NOT_FOUND",
                        "Không tìm thấy đơn đặt phòng của bạn."));
        var lines = jdbc.query("""
                SELECT subtotal,free_cancel_hours,cancellation_fee_percent
                FROM hotel.reservation_details WHERE reservation_id=? ORDER BY id
                """, (rs,row) -> new CancellationQuote.Line(rs.getBigDecimal("subtotal"),
                        rs.getObject("free_cancel_hours") == null ? null : new CancellationPolicy(rs.getInt("free_cancel_hours"),
                                rs.getBigDecimal("cancellation_fee_percent"))), parent.id());
        return new Context(parent.id(),parent.code(),parent.status(),parent.checkinAt(),parent.total(),parent.paid(),
                parent.refunded(),parent.pending(),lines);
    }
    public Context scoped(Long branch,String code,boolean lock){
        var params=new ArrayList<Object>();params.add(code);
        String scope="";if(branch!=null){scope=" AND branch_id=?";params.add(branch);}
        long customer=jdbc.query("SELECT customer_id FROM hotel.reservations WHERE code=?"+scope+(lock?" FOR UPDATE":""),
            (rs,row)->rs.getLong(1),params.toArray()).stream().findFirst()
            .orElseThrow(()->new BookingReadException(404,"RESERVATION_NOT_FOUND","Reservation not found within your permitted branch scope."));
        return owned(customer,code);
    }
    public List<Payment> refundablePayments(long reservation) {
        return jdbc.query("""
                SELECT p.id,p.method,p.amount-coalesce((SELECT sum(f.amount) FROM hotel.refunds f
                    WHERE f.payment_id=p.id AND f.status IN ('PENDING','DONE')),0) AS available
                FROM hotel.payments p WHERE p.reservation_id=? AND p.status='PAID' ORDER BY p.id
                """,(rs,row)->new Payment(rs.getLong("id"),rs.getString("method"),rs.getBigDecimal("available")),reservation);
    }
    public Optional<ReservationCancellation> cancellation(long reservation) {
        return jdbc.query("""
                SELECT c.*,r.code FROM hotel.reservation_cancellations c JOIN hotel.reservations r ON r.id=c.reservation_id
                WHERE c.reservation_id=?
                """,(rs,row)->new ReservationCancellation(reservation,rs.getString("code"),rs.getObject("request_id",UUID.class),
                        rs.getString("reason"),rs.getBigDecimal("fee"),rs.getBigDecimal("retained"),rs.getBigDecimal("refund_total"),
                        rs.getTimestamp("created_at").toInstant(),List.of()),reservation).stream().findFirst().map(c ->
                new ReservationCancellation(c.reservationId(),c.code(),c.requestId(),c.reason(),c.fee(),c.retained(),c.refundTotal(),c.cancelledAt(),
                        jdbc.query("""
                                SELECT f.id,f.payment_id,p.method,f.amount,f.status FROM hotel.refunds f
                                JOIN hotel.payments p ON p.id=f.payment_id WHERE f.reservation_id=? ORDER BY f.id
                                """,(rs,row)->new ReservationCancellation.Refund(rs.getLong(1),rs.getLong(2),rs.getString(3),
                                        rs.getBigDecimal(4),rs.getString(5)),reservation)));
    }
    public ReservationCancellation cancel(Context context,UUID request,String reason,CancellationQuote quote,long actor) {
        return cancel(context,request,reason,quote,actor,null);
    }
    public Optional<StaffRequest> staffRequest(long reservation){return jdbc.query("""
        SELECT actor_id,(after_data->>'waiveFee')::boolean AS waive_fee,after_data->>'waiverReason' AS waiver_reason,
          (after_data->>'policyFee')::numeric AS policy_fee,host(ip) AS ip
        FROM hotel.audit_logs WHERE action='STAFF_CANCELLATION' AND entity_name='reservations' AND entity_id=? ORDER BY id LIMIT 1
        """,(rs,row)->new StaffRequest(rs.getLong("actor_id"),rs.getBoolean("waive_fee"),rs.getString("waiver_reason"),rs.getBigDecimal("policy_fee"),rs.getString("ip")),reservation).stream().findFirst();}
    public ReservationCancellation cancelStaff(Context context,UUID request,String reason,CancellationQuote quote,StaffRequest staff){
        return cancel(context,request,reason,quote,staff.actor(),staff);
    }
    private ReservationCancellation cancel(Context context,UUID request,String reason,CancellationQuote quote,long actor,StaffRequest staff) {
        jdbc.query("SELECT hotel.cancel_reservation(?,?)",rs->{},context.id(),reason);
        jdbc.update("""
                INSERT INTO hotel.reservation_cancellations(reservation_id,request_id,reason,fee,retained,refund_total,actor_id)
                VALUES(?,?,?,?,?,?,?)
                """,context.id(),request,reason,quote.fee(),quote.retained(),quote.refundTotal(),actor);
        if(staff==null)jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,after_data,ip)
                VALUES(?,'CUSTOMER_CANCELLATION','reservations',?,
                    jsonb_build_object('requestId',?::text,'reason',?::text,'fee',?::numeric,'retained',?::numeric,'refundTotal',?::numeric),?::inet)
                """,actor,context.id(),request.toString(),reason,quote.fee(),quote.retained(),quote.refundTotal(),com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
        else jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
            VALUES(?,'STAFF_CANCELLATION','reservations',?,jsonb_build_object('status',?::text),
              jsonb_build_object('status','CANCELLED','requestId',?::text,'reason',?::text,'fee',?::numeric,
                'retained',?::numeric,'refundTotal',?::numeric,'waiveFee',?::boolean,'waiverReason',?::text,'policyFee',?::numeric),?::inet)
            """,actor,context.id(),context.status(),request.toString(),reason,quote.fee(),quote.retained(),quote.refundTotal(),staff.waiveFee(),staff.waiverReason(),staff.policyFee(),staff.ip());
        return cancellation(context.id()).orElseThrow();
    }
    public void notice(long reservation,String key,String subject,String message) {
        jdbc.update("""
                INSERT INTO hotel.reservation_notice_requests(reservation_id,event_key,subject,message) VALUES(?,?,?,?)
                ON CONFLICT(event_key) DO NOTHING
                """,reservation,key,subject,message);
    }
    public ReservationCancellation.CashPage cashQueue(Long branchId, String statusFilter, String search, int page) {
        var baseParams = new ArrayList<Object>();
        var base = new StringBuilder("""
                FROM hotel.refunds f
                JOIN hotel.payments p ON p.id=f.payment_id
                JOIN hotel.reservations r ON r.id=f.reservation_id
                JOIN hotel.branches b ON b.id=r.branch_id
                JOIN hotel.customers c ON c.id=r.customer_id
                LEFT JOIN hotel.reservation_guest_contacts gc ON gc.reservation_id=r.id
                LEFT JOIN hotel.reservation_cancellations rc ON rc.reservation_id=r.id
                LEFT JOIN hotel.users u ON u.id=f.recorded_by
                WHERE p.method='CASH' AND p.status='PAID'
                    AND (rc.reservation_id IS NOT NULL
                        OR EXISTS(SELECT 1 FROM hotel.reservation_change_refunds l WHERE l.refund_id=f.id)
                        OR EXISTS(SELECT 1 FROM hotel.no_show_refunds l WHERE l.refund_id=f.id)
                        OR (f.status='PENDING' AND r.status='CHECKED_IN')
                        OR (f.status='DONE' AND r.status IN ('CHECKED_IN','CHECKED_OUT')))
                """);
        if (branchId != null) {
            base.append(" AND r.branch_id=?");
            baseParams.add(branchId);
        }
        if (search != null && !search.isBlank()) {
            String like = "%" + search.strip().toLowerCase(Locale.ROOT) + "%";
            base.append(" AND (lower(r.code) LIKE ? OR lower(coalesce(nullif(btrim(gc.full_name),''),c.full_name,'')) LIKE ? OR coalesce(nullif(btrim(gc.phone),''),c.phone,'') LIKE ?)");
            baseParams.add(like); baseParams.add(like); baseParams.add(like);
        }
        record Counts(long pendingCount, BigDecimal pendingAmount, long doneCount) {}
        var counts = jdbc.queryForObject(
                "SELECT count(*) FILTER (WHERE f.status='PENDING'), coalesce(sum(f.amount) FILTER (WHERE f.status='PENDING'),0), count(*) FILTER (WHERE f.status='DONE') " + base,
                (rs, row) -> new Counts(rs.getLong(1), rs.getBigDecimal(2), rs.getLong(3)), baseParams.toArray());
        var listParams = new ArrayList<>(baseParams);
        var where = new StringBuilder(base);
        String orderBy;
        if ("DONE".equals(statusFilter)) {
            where.append(" AND f.status='DONE'");
            orderBy = " ORDER BY coalesce(f.completed_at,f.created_at) DESC,f.id DESC";
        } else if ("ALL".equals(statusFilter)) {
            where.append(" AND f.status IN ('PENDING','DONE')");
            orderBy = " ORDER BY CASE WHEN f.status='PENDING' THEN 0 ELSE 1 END, coalesce(f.completed_at,f.created_at) DESC,f.id DESC";
        } else {
            where.append(" AND f.status='PENDING'");
            orderBy = " ORDER BY f.created_at,f.id";
        }
        long total = jdbc.queryForObject("SELECT count(*) " + where, Long.class, listParams.toArray());
        listParams.add(((long) page - 1) * 20);
        var items = jdbc.query("""
                SELECT f.id,f.reservation_id,f.payment_id,r.code,r.branch_id,b.name AS branch_name,
                    coalesce(nullif(btrim(gc.full_name),''),c.full_name,'') AS guest_name,
                    coalesce(nullif(btrim(gc.phone),''),c.phone,'') AS guest_phone,
                    r.status::text AS reservation_status,
                    CASE
                        WHEN EXISTS(SELECT 1 FROM hotel.reservation_change_refunds l WHERE l.refund_id=f.id) THEN 'CHANGE'
                        WHEN EXISTS(SELECT 1 FROM hotel.no_show_refunds l WHERE l.refund_id=f.id) THEN 'NO_SHOW'
                        WHEN rc.reservation_id IS NOT NULL THEN 'CANCELLATION'
                        ELSE 'CHECKOUT'
                    END AS refund_source,
                    coalesce(nullif(btrim(f.reason),''),rc.reason,'') AS reason,
                    f.amount,f.status,f.created_at,f.completed_at,
                    CASE WHEN f.status='DONE' THEN u.full_name ELSE NULL END AS completed_by
                """ + where + orderBy + " LIMIT 20 OFFSET ?",
                (rs, row) -> new ReservationCancellation.CashTask(
                        rs.getLong("id"), rs.getLong("reservation_id"), rs.getLong("payment_id"), rs.getString("code"),
                        rs.getLong("branch_id"), rs.getString("branch_name"),
                        rs.getString("guest_name"), rs.getString("guest_phone"),
                        rs.getString("reservation_status"), rs.getString("refund_source"), rs.getString("reason"),
                        rs.getBigDecimal("amount"), rs.getString("status"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toInstant(),
                        rs.getString("completed_by")),
                listParams.toArray());
        return new ReservationCancellation.CashPage(items, page, 20, total,
                counts.pendingCount(), counts.pendingAmount(), counts.doneCount());
    }
    public Optional<Long> findReservationIdByCode(String code) {
        return jdbc.query("SELECT id FROM hotel.reservations WHERE upper(code)=upper(?)",
                (rs, row) -> rs.getLong(1), code.strip()).stream().findFirst();
    }
    public ReservationMeta reservationMeta(long reservationId) {
        return jdbc.queryForObject("""
                SELECT b.name,
                    coalesce(nullif(btrim(gc.full_name),''),c.full_name,'') AS guest_name,
                    coalesce(nullif(btrim(gc.phone),''),c.phone,'') AS guest_phone
                FROM hotel.reservations r
                JOIN hotel.branches b ON b.id=r.branch_id
                JOIN hotel.customers c ON c.id=r.customer_id
                LEFT JOIN hotel.reservation_guest_contacts gc ON gc.reservation_id=r.id
                WHERE r.id=?
                """, (rs, row) -> new ReservationMeta(rs.getString(1), rs.getString(2), rs.getString(3)), reservationId);
    }
    public List<ReservationCancellation.CheckoutPaymentOption> checkoutPayments(long reservationId) {
        return jdbc.query("""
                SELECT p.id,p.method,p.amount,
                    coalesce((SELECT sum(f.amount) FROM hotel.refunds f WHERE f.payment_id=p.id AND f.status IN ('PENDING','DONE')),0) AS allocated,
                    p.paid_at,p.created_at
                FROM hotel.payments p
                WHERE p.reservation_id=? AND p.status='PAID'
                ORDER BY p.id
                """, (rs, row) -> {
            var amount = rs.getBigDecimal("amount");
            var allocated = rs.getBigDecimal("allocated");
            var ts = rs.getTimestamp("paid_at") != null ? rs.getTimestamp("paid_at") : rs.getTimestamp("created_at");
            return new ReservationCancellation.CheckoutPaymentOption(
                    rs.getLong("id"), rs.getString("method"), amount, allocated,
                    amount.subtract(allocated).max(BigDecimal.ZERO),
                    ts == null ? null : ts.toInstant());
        }, reservationId);
    }
    public List<ReservationCancellation.CheckoutRefundItem> checkoutRefunds(long reservationId) {
        return jdbc.query("""
                SELECT f.id,f.payment_id,p.method,f.amount,f.status,coalesce(f.reason,'') AS reason,
                    f.created_at,f.completed_at,CASE WHEN f.status='DONE' THEN u.full_name ELSE NULL END AS completed_by
                FROM hotel.refunds f
                JOIN hotel.payments p ON p.id=f.payment_id
                LEFT JOIN hotel.users u ON u.id=f.recorded_by
                WHERE f.reservation_id=?
                ORDER BY f.id
                """, (rs, row) -> new ReservationCancellation.CheckoutRefundItem(
                rs.getLong("id"), rs.getLong("payment_id"), rs.getString("method"),
                rs.getBigDecimal("amount"), rs.getString("status"), rs.getString("reason"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toInstant(),
                rs.getString("completed_by")), reservationId);
    }
}
