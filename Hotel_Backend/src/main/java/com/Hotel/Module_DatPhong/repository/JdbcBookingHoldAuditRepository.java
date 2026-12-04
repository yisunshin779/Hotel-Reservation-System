package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_NhatKy.repository.AuditRequestMetadata;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Adds the authenticated business event; does not rewrite the routine's historical/system log. */
@Repository
public class JdbcBookingHoldAuditRepository implements BookingHoldAuditRepository {
    private final JdbcTemplate jdbc;
    public JdbcBookingHoldAuditRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public void created(long customer,long reservation,UUID requestId){
        int written=jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,after_data,ip)
            SELECT c.user_id,'CUSTOMER_HOLD_CREATED','reservations',r.id,
              jsonb_build_object('requestId',?::text,'code',r.code,'status',r.status,'branchId',r.branch_id,
                'checkIn',r.check_in,'checkOut',r.check_out,'guestCount',r.guest_count,'total',r.quoted_total,
                'holdExpiresAt',r.hold_expires_at,'rooms',coalesce((SELECT jsonb_agg(jsonb_build_object('roomTypeId',d.room_type_id,
                    'quantity',d.quantity,'subtotal',d.subtotal) ORDER BY d.id) FROM hotel.reservation_details d WHERE d.reservation_id=r.id),'[]'::jsonb)),?::inet
            FROM hotel.reservations r JOIN hotel.customers c ON c.id=r.customer_id
            WHERE r.id=? AND c.id=? AND c.user_id IS NOT NULL
            """,requestId.toString(),AuditRequestMetadata.remoteAddress(),reservation,customer);
        if(written!=1)throw new IllegalStateException("The authenticated booking hold audit could not be recorded.");
    }
}
