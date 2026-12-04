package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import static com.Hotel.Module_DatPhong.repository.JdbcGuestReservationRepository.instant;

/** Infrastructure mapper shared only after the caller has scoped and loaded the parent reservation. */
@Component
public class JdbcReservationDetailReader {
    private final JdbcTemplate jdbc;
    public JdbcReservationDetailReader(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public ReservationView.Detail read(ReservationView reservation){
        long id=reservation.reservationId();
        var guest=jdbc.queryForObject("""
                SELECT coalesce(g.full_name,contact.full_name,c.full_name) AS full_name,
                    coalesce(contact.email,c.email) AS email,coalesce(contact.phone,c.phone) AS phone,g.identity_document
                FROM hotel.reservations r JOIN hotel.customers c ON c.id=r.customer_id
                LEFT JOIN hotel.stay_guests g ON g.reservation_id=r.id
                LEFT JOIN hotel.reservation_guest_contacts contact ON contact.reservation_id=r.id WHERE r.id=?
                """,(rs,row)->new ReservationView.Guest(rs.getString("full_name"),rs.getString("email"),rs.getString("phone"),
                        rs.getString("identity_document")),id);
        var rooms=jdbc.query("""
                SELECT d.*,t.name FROM hotel.reservation_details d JOIN hotel.room_types t ON t.id=d.room_type_id
                WHERE d.reservation_id=? ORDER BY d.id
                """,(rs,row)->new ReservationView.Room(rs.getLong("id"),rs.getLong("room_type_id"),rs.getString("name"),
                        rs.getInt("quantity"),rs.getBigDecimal("subtotal"),rs.getObject("free_cancel_hours")==null?null:
                        new CancellationPolicy(rs.getInt("free_cancel_hours"),rs.getBigDecimal("cancellation_fee_percent"))),id);
        var nights=jdbc.query("""
                SELECT n.* FROM hotel.reservation_nights n JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id
                WHERE d.reservation_id=? ORDER BY n.stay_date,d.id
                """,(rs,row)->new ReservationView.Night(rs.getLong("reservation_detail_id"),rs.getDate("stay_date").toLocalDate(),
                        rs.getInt("quantity"),rs.getBigDecimal("nightly_price")),id);
        var payments=jdbc.query("SELECT * FROM hotel.payments WHERE reservation_id=? ORDER BY id",
                (rs,row)->new ReservationView.Payment(rs.getLong("id"),rs.getString("method"),rs.getString("status"),
                        rs.getBigDecimal("amount"),instant(rs,"paid_at"),rs.getString("obligation_key")),id);
        var refunds=jdbc.query("SELECT * FROM hotel.refunds WHERE reservation_id=? ORDER BY id",
                (rs,row)->new ReservationView.Refund(rs.getLong("id"),rs.getLong("payment_id"),rs.getBigDecimal("amount"),
                        rs.getString("status"),rs.getString("reason")),id);
        var services=jdbc.query("""
                SELECT s.*,c.name FROM hotel.service_usages s JOIN hotel.services c ON c.id=s.service_id
                WHERE s.reservation_id=? ORDER BY s.used_at,s.id
                """,(rs,row)->new ReservationView.Service(rs.getLong("id"),rs.getString("name"),rs.getInt("quantity"),
                        rs.getBigDecimal("unit_price"),instant(rs,"used_at"),rs.getString("note"),instant(rs,"voided_at")),id);
        var assignments=jdbc.query("""
                SELECT a.*,r.room_number FROM hotel.room_assignments a JOIN hotel.reservation_details d ON d.id=a.reservation_detail_id
                JOIN hotel.rooms r ON r.id=a.room_id WHERE d.reservation_id=? ORDER BY a.id
                """,(rs,row)->new ReservationView.Assignment(rs.getLong("room_id"),rs.getString("room_number"),
                        instant(rs,"assigned_at"),instant(rs,"released_at")),id);
        String note=jdbc.queryForObject("SELECT special_requests FROM hotel.reservations WHERE id=?",String.class,id);
        // The service supplies permitted actions after checking the same consistent snapshot.
        return new ReservationView.Detail(reservation,guest,note,rooms,nights,payments,refunds,services,assignments,List.of());
    }
}
