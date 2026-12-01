package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcRoomTypeDetailRepository implements RoomTypeDetailRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public JdbcRoomTypeDetailRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    private List<String> amenities(String value){
        if(value==null || value.isBlank())return List.of();
        if(value.stripLeading().startsWith("[")) {
            try {return json.readValue(value,new TypeReference<List<String>>(){});}
            catch(com.fasterxml.jackson.core.JsonProcessingException ignored){ /* legacy text remains readable */ }
        }
        return Arrays.stream(value.split(",")).map(String::trim).filter(item->!item.isEmpty()).toList();
    }
    public RoomTypeDetail.Metadata metadata(long id){
        return jdbc.query("""
                SELECT t.*,b.name AS branch_name FROM hotel.room_types t JOIN hotel.branches b ON b.id=t.branch_id
                WHERE t.id=? AND t.active AND t.deleted_at IS NULL AND b.active AND b.deleted_at IS NULL
                """,(rs,row)->new RoomTypeDetail.Metadata(rs.getLong("id"),"hotel:"+rs.getLong("id"),rs.getLong("branch_id"),
                        rs.getString("branch_name"),rs.getString("name"),rs.getString("description"),rs.getBigDecimal("area_m2"),
                        rs.getString("bed_type"),rs.getInt("capacity"),amenities(rs.getString("amenities")),
                        Arrays.stream((Object[])rs.getArray("images").getArray()).map(Object::toString).toList(),rs.getString("view_description")),id)
                .stream().findFirst().orElseThrow(()->new BookingReadException(404,"ROOM_TYPE_NOT_FOUND","Không tìm thấy loại phòng đang cung cấp."));
    }
    public RoomOffer quote(RoomTypeDetail.Metadata type,LocalDate from,LocalDate to,int quantity){
        var prices=jdbc.query("""
                SELECT d::date AS day,hotel.nightly_rate(?,d::date) AS price,hotel.available_count(?,d::date) AS available
                FROM generate_series(?::date,(?::date-1)::timestamp,interval '1 day') d ORDER BY d
                """,(rs,row)->new Day(rs.getDate("day").toLocalDate(),rs.getBigDecimal("price"),rs.getInt("available")),type.id(),type.id(),from,to);
        BigDecimal total=prices.stream().map(Day::price).reduce(BigDecimal.ZERO,BigDecimal::add).multiply(BigDecimal.valueOf(quantity));
        BigDecimal base=jdbc.queryForObject("SELECT base_price FROM hotel.room_types WHERE id=?",BigDecimal.class,type.id());
        return new RoomOffer(type.id(),type.name(),prices.stream().mapToInt(Day::available).min().orElse(0),base,type.capacity(),
                quantity,prices.size(),total,prices.stream().map(day->new RoomOffer.NightPrice(day.date(),day.price())).toList(),type.branchId(),type.branchName());
    }
    private record Day(LocalDate date,BigDecimal price,int available) {}
    public RoomTypeDetail.Reviews reviews(long type,int page){
        var summary=jdbc.queryForMap("""
                SELECT count(*) AS total,avg(v.score) AS average FROM hotel.reviews v
                JOIN hotel.reservations r ON r.id=v.reservation_id WHERE v.room_type_id=? AND r.status='CHECKED_OUT'
                """,type);
        var items=jdbc.query("""
                SELECT v.* FROM hotel.reviews v JOIN hotel.reservations r ON r.id=v.reservation_id
                WHERE v.room_type_id=? AND r.status='CHECKED_OUT' ORDER BY v.created_at DESC,v.id DESC LIMIT 10 OFFSET ?
                """,
                (rs,row)->new RoomTypeDetail.Review(rs.getInt("score"),rs.getObject("cleanliness",Integer.class),
                        rs.getObject("location_score",Integer.class),rs.getObject("service_score",Integer.class),
                        rs.getObject("amenities_score",Integer.class),rs.getString("content"),rs.getTimestamp("created_at").toInstant()),type,((long)page-1)*10);
        return new RoomTypeDetail.Reviews(items,page,10,((Number)summary.get("total")).longValue(),(BigDecimal)summary.get("average"));
    }
}
