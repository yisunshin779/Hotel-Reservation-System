package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcStaffReservationRepository implements StaffReservationRepository {
    private static final String JOINS="""
        JOIN hotel.customers c ON c.id=r.customer_id
        LEFT JOIN hotel.reservation_guest_contacts contact ON contact.reservation_id=r.id
        LEFT JOIN hotel.stay_guests g ON g.reservation_id=r.id
        """;
    private static final String EXTRA="""
        ,c.id AS customer_id,c.full_name AS customer_name,c.email AS customer_email,c.phone AS customer_phone,
        coalesce(CASE WHEN g.verification_valid THEN g.full_name END,contact.full_name,c.full_name) AS guest_name,
        coalesce(contact.email,c.email) AS guest_email,coalesce(contact.phone,c.phone) AS guest_phone,g.identity_document
        """;
    private static final String SELECT=JdbcGuestReservationRepository.SELECT.replace(" FROM hotel.reservations",EXTRA+" FROM hotel.reservations")+JOINS;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final JdbcReservationDetailReader reader;
    public JdbcStaffReservationRepository(JdbcTemplate jdbc,JdbcReservationDetailReader reader){this.jdbc=jdbc;this.named=new NamedParameterJdbcTemplate(jdbc);this.reader=reader;}
    public java.time.Instant now(){return jdbc.queryForObject("SELECT clock_timestamp()",java.sql.Timestamp.class).toInstant();}
    private StaffReservationView.Customer customer(ResultSet rs)throws SQLException{return new StaffReservationView.Customer(rs.getLong("customer_id"),rs.getString("customer_name"),rs.getString("customer_email"),rs.getString("customer_phone"));}
    private StaffReservationView.Item item(ResultSet rs,int row)throws SQLException{
        var reservation=JdbcGuestReservationRepository.summary(rs,row);
        return new StaffReservationView.Item(reservation,customer(rs),new ReservationView.Guest(rs.getString("guest_name"),rs.getString("guest_email"),rs.getString("guest_phone"),rs.getString("identity_document")),types(reservation.reservationId()));
    }
    private List<StaffReservationView.Type> types(long reservation){return jdbc.query("""
        SELECT d.room_type_id,t.name,d.quantity FROM hotel.reservation_details d JOIN hotel.room_types t ON t.id=d.room_type_id
        WHERE d.reservation_id=? ORDER BY d.id
        """,(rs,row)->new StaffReservationView.Type(rs.getLong(1),rs.getString(2),rs.getInt(3)),reservation);}
    private void contains(StringBuilder where,MapSqlParameterSource p,String value,String key,String... columns){
        if(value==null)return;
        where.append(" AND (");for(int i=0;i<columns.length;i++){if(i>0)where.append(" OR ");where.append("strpos(lower(coalesce(").append(columns[i]).append(",'')),lower(:").append(key).append("))>0");}where.append(')');p.addValue(key,value);
    }
    public StaffReservationView.Page search(Long branch,StaffReservationView.Filter f){
        var p=new MapSqlParameterSource();var where=new StringBuilder(" WHERE true");
        if(branch!=null){where.append(" AND r.branch_id=:branch");p.addValue("branch",branch);}
        if(f.status()!=null){where.append(" AND r.status::text=:status");p.addValue("status",f.status());}
        contains(where,p,f.code(),"code","r.code");contains(where,p,f.name(),"name","c.full_name","contact.full_name","g.full_name");
        contains(where,p,f.email(),"email","c.email","contact.email");contains(where,p,f.phone(),"phone","c.phone","contact.phone");
        String[] keys={"inFrom","inTo","outFrom","outTo"};String[] expressions={"r.check_in>=","r.check_in<=","r.check_out>=","r.check_out<="};
        java.time.LocalDate[] dates={f.checkInFrom(),f.checkInTo(),f.checkOutFrom(),f.checkOutTo()};
        for(int i=0;i<dates.length;i++)if(dates[i]!=null){where.append(" AND ").append(expressions[i]).append(':').append(keys[i]);p.addValue(keys[i],dates[i]);}
        long total=named.queryForObject("SELECT count(*)"+JdbcGuestReservationRepository.FROM+JOINS+where,p,Long.class);
        p.addValue("offset",((long)f.page()-1)*20);
        var items=named.query(SELECT+where+" ORDER BY r.created_at DESC,r.id DESC LIMIT 20 OFFSET :offset",p,this::item);
        return new StaffReservationView.Page(items,f.page(),20,total);
    }
    public StaffReservationView.Detail detail(Long branch,String code){
        var p=new MapSqlParameterSource("code",code);String scope="";
        if(branch!=null){scope=" AND r.branch_id=:branch";p.addValue("branch",branch);}
        // Scope the parent before loading children. The service holds one repeatable-read snapshot.
        return named.query(SELECT+" WHERE r.code=:code"+scope,p,(rs,row)->{
            var parent=JdbcGuestReservationRepository.summary(rs,row);
            return new StaffReservationView.Detail(reader.read(parent),customer(rs),rs.getInt("version"),StaffReservationView.readOnly(parent.status()),null);
        }).stream().findFirst().orElseThrow(()->new BookingReadException(404,"RESERVATION_NOT_FOUND","Reservation not found within the permitted branch scope."));
    }
}
