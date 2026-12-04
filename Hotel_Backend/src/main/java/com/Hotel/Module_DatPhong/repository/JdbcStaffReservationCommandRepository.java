package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcStaffReservationCommandRepository implements StaffReservationCommandRepository {
    private final JdbcTemplate jdbc;
    public JdbcStaffReservationCommandRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public ReservationNotes lockWithinScope(String code,Long branch){
        var args=new ArrayList<Object>();args.add(code);String scope="";if(branch!=null){scope=" AND branch_id=?";args.add(branch);}
        return jdbc.query("SELECT id,code,status,special_requests,version FROM hotel.reservations WHERE code=?"+scope+" FOR UPDATE",
            (rs,row)->new ReservationNotes(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getInt(5)),args.toArray()).stream().findFirst()
            .orElseThrow(()->new BookingReadException(404,"RESERVATION_NOT_FOUND","Reservation not found within the permitted branch scope."));
    }
    public ReservationNotes updateNotes(ReservationNotes before,String notes,long actor,String ip){
        int changed=jdbc.update("UPDATE hotel.reservations SET special_requests=?,version=version+1,updated_at=clock_timestamp() WHERE id=? AND version=?",notes,before.reservationId(),before.version());
        if(changed!=1)throw new BookingReadException(409,"STALE_RESERVATION_VERSION","The reservation changed; reload before editing notes.");
        jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
            VALUES(?,'RESERVATION_NOTES_UPDATED','reservations',?,jsonb_build_object('specialRequests',?::text,'version',?::integer),
              jsonb_build_object('specialRequests',?::text,'version',?::integer),?::inet)
            """,actor,before.reservationId(),before.specialRequests(),before.version(),notes,before.version()+1,ip);
        return new ReservationNotes(before.reservationId(),before.code(),before.status(),notes,before.version()+1);
    }
    public ReservationGuestContact lockGuestContactWithinScope(String code,Long branch){
        String sql="""
            SELECT r.id,r.code,r.status,c.full_name,c.email,c.phone,r.version,coalesce(g.verification_valid,false) AS verification_valid
            FROM hotel.reservations r JOIN hotel.reservation_guest_contacts c ON c.reservation_id=r.id
            LEFT JOIN hotel.stay_guests g ON g.reservation_id=r.id WHERE r.code=?
            """+(branch==null?"":" AND r.branch_id=?")+" FOR UPDATE OF r,c";
        Object[] args=branch==null?new Object[]{code}:new Object[]{code,branch};
        return jdbc.query(sql,(rs,row)->new ReservationGuestContact(rs.getLong("id"),rs.getString("code"),rs.getString("status"),
            rs.getString("full_name"),rs.getString("email"),rs.getString("phone"),rs.getInt("version"),rs.getBoolean("verification_valid")),args)
            .stream().findFirst().orElseThrow(()->new BookingReadException(404,"RESERVATION_NOT_FOUND","Reservation or guest contact was not found within the permitted branch scope."));
    }
    public ReservationGuestContact updateGuestContact(ReservationGuestContact before,String name,String email,String phone,long actor,String ip){
        int changed=jdbc.update("UPDATE hotel.reservations SET version=version+1,updated_at=clock_timestamp() WHERE id=? AND version=?",before.reservationId(),before.version());
        if(changed!=1)throw new BookingReadException(409,"STALE_RESERVATION_VERSION","The reservation changed; reload before editing.");
        jdbc.update("UPDATE hotel.reservation_guest_contacts SET full_name=?,email=?,phone=? WHERE reservation_id=?",name,email,phone,before.reservationId());
        boolean nameChanged=!java.util.Objects.equals(before.fullName(),name);
        if(nameChanged)jdbc.update("UPDATE hotel.stay_guests SET verification_valid=false WHERE reservation_id=?",before.reservationId());
        jdbc.update("""
            INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,before_data,after_data,ip)
            VALUES(?,'RESERVATION_GUEST_CONTACT_UPDATED','reservations',?,jsonb_build_object('fullName',?::text,'email',?::text,'phone',?::text,'version',?::integer),
              jsonb_build_object('fullName',?::text,'email',?::text,'phone',?::text,'version',?::integer,'verificationValid',?::boolean),?::inet)
            """,actor,before.reservationId(),before.fullName(),before.email(),before.phone(),before.version(),name,email,phone,before.version()+1,
                nameChanged?false:before.verificationValid(),ip);
        return new ReservationGuestContact(before.reservationId(),before.code(),before.status(),name,email,phone,before.version()+1,
                nameChanged?false:before.verificationValid());
    }

}
