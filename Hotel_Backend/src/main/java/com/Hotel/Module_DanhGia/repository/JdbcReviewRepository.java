package com.Hotel.Module_DanhGia.repository;

import com.Hotel.Module_DanhGia.entity.Review;
import com.Hotel.Module_DanhGia.entity.ReviewDraft;
import com.Hotel.Module_DanhGia.entity.ReviewException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcReviewRepository implements ReviewRepository {
    private final JdbcTemplate jdbc;
    public JdbcReviewRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}

    public Reservation reservation(String code,boolean lock){
        return jdbc.query("""
            SELECT r.id,r.code,r.customer_id,r.status::text AS status,r.check_out,
              (clock_timestamp() AT TIME ZONE b.timezone)::date AS branch_today
            FROM hotel.reservations r JOIN hotel.branches b ON b.id=r.branch_id WHERE r.code=?
            """+(lock?" FOR UPDATE OF r":""),(rs,row)->new Reservation(rs.getLong("id"),rs.getString("code"),
                rs.getLong("customer_id"),rs.getString("status"),rs.getDate("check_out").toLocalDate(),
                rs.getDate("branch_today").toLocalDate()),code).stream().findFirst()
            .orElseThrow(()->new ReviewException(404,"RESERVATION_NOT_FOUND","Reservation not found."));
    }
    public List<Long> purchasedRoomTypes(long reservationId){
        return jdbc.queryForList("SELECT DISTINCT room_type_id FROM hotel.reservation_details WHERE reservation_id=? ORDER BY room_type_id",Long.class,reservationId);
    }
    private Review map(ResultSet rs,int row)throws SQLException{
        return new Review(rs.getLong("id"),rs.getString("reservation_code"),rs.getLong("room_type_id"),rs.getInt("score"),
            rs.getObject("cleanliness",Integer.class),rs.getObject("location_score",Integer.class),
            rs.getObject("service_score",Integer.class),rs.getObject("amenities_score",Integer.class),rs.getString("content"),
            rs.getTimestamp("created_at").toInstant(),rs.getTimestamp("updated_at").toInstant());
    }
    private static final String SELECT="""
        SELECT v.*,r.code AS reservation_code FROM hotel.reviews v
        JOIN hotel.reservations r ON r.id=v.reservation_id WHERE v.reservation_id=?
        """;
    public Optional<Review> review(long reservationId,boolean lock){
        return jdbc.query(SELECT+(lock?" FOR UPDATE OF v":""),this::map,reservationId).stream().findFirst();
    }
    public Review create(Reservation reservation,long roomTypeId,ReviewDraft draft){
        return jdbc.queryForObject("""
            INSERT INTO hotel.reviews(reservation_id,room_type_id,score,cleanliness,location_score,service_score,amenities_score,content)
            VALUES(?,?,?,?,?,?,?,?) RETURNING id,reservation_id,room_type_id,score,cleanliness,location_score,service_score,amenities_score,content,created_at,updated_at
            """,(rs,row)->new Review(rs.getLong("id"),reservation.code(),rs.getLong("room_type_id"),rs.getInt("score"),
                rs.getObject("cleanliness",Integer.class),rs.getObject("location_score",Integer.class),
                rs.getObject("service_score",Integer.class),rs.getObject("amenities_score",Integer.class),rs.getString("content"),
                rs.getTimestamp("created_at").toInstant(),rs.getTimestamp("updated_at").toInstant()),reservation.id(),roomTypeId,
                draft.score(),draft.cleanliness(),draft.locationScore(),draft.serviceScore(),draft.amenitiesScore(),draft.content());
    }
    public Review update(Reservation reservation,Review before,long roomTypeId,ReviewDraft draft){
        return jdbc.queryForObject("""
            UPDATE hotel.reviews SET room_type_id=?,score=?,cleanliness=?,location_score=?,service_score=?,amenities_score=?,content=?,updated_at=clock_timestamp()
            WHERE id=? RETURNING id,room_type_id,score,cleanliness,location_score,service_score,amenities_score,content,created_at,updated_at
            """,(rs,row)->new Review(rs.getLong("id"),reservation.code(),rs.getLong("room_type_id"),rs.getInt("score"),
                rs.getObject("cleanliness",Integer.class),rs.getObject("location_score",Integer.class),
                rs.getObject("service_score",Integer.class),rs.getObject("amenities_score",Integer.class),rs.getString("content"),
                rs.getTimestamp("created_at").toInstant(),rs.getTimestamp("updated_at").toInstant()),
                roomTypeId,draft.score(),draft.cleanliness(),draft.locationScore(),draft.serviceScore(),draft.amenitiesScore(),draft.content(),before.id());
    }
    public Instant now(){return jdbc.queryForObject("SELECT clock_timestamp()",java.sql.Timestamp.class).toInstant();}
}
