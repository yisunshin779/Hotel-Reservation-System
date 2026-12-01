package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.RoomSearchCriteria;
import com.Hotel.Module_DatPhong.entity.RoomOffer;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcRoomSearchRepository implements RoomSearchRepository {
    private final NamedParameterJdbcTemplate jdbc;
    public JdbcRoomSearchRepository(JdbcTemplate jdbc) { this.jdbc=new NamedParameterJdbcTemplate(jdbc); }
    public List<RoomOffer> search(RoomSearchCriteria request) {
        var parameters=new MapSqlParameterSource().addValue("arrival",request.ngayNhan()).addValue("departure",request.ngayTra())
                .addValue("quantity",request.soLuongPhong(),java.sql.Types.INTEGER)
                .addValue("guests",(long)request.soNguoiLon()+request.soTreEm());
        var sql=new StringBuilder("""
                SELECT rt.id,rt.name,rt.base_price,rt.capacity,rt.branch_id,b.name AS branch_name,
                    stock.rooms,stock.nights,stock.per_room,stock.prices,q.wanted
                FROM hotel.room_types rt
                JOIN hotel.branches b ON b.id=rt.branch_id AND b.active AND b.deleted_at IS NULL
                CROSS JOIN LATERAL (
                    SELECT min(hotel.available_count(rt.id,d::date)) AS rooms,count(*)::integer AS nights,
                        sum(hotel.nightly_rate(rt.id,d::date)) AS per_room,
                        array_agg(hotel.nightly_rate(rt.id,d::date) ORDER BY d) AS prices
                    FROM generate_series(cast(:arrival AS date)::timestamp,cast(:departure AS date)-1,interval '1 day') d
                ) stock
                CROSS JOIN LATERAL (
                    SELECT coalesce(cast(:quantity AS integer),ceil(cast(:guests AS numeric)/rt.capacity)::integer) AS wanted
                ) q
                WHERE rt.active AND rt.deleted_at IS NULL AND q.wanted>=1
                    AND stock.rooms>=q.wanted AND q.wanted::bigint*rt.capacity>=:guests
                """);
        if(request.chiNhanhId()!=null) { sql.append(" AND rt.branch_id=:branch"); parameters.addValue("branch",request.chiNhanhId()); }
        if(request.maLoaiPhong()!=null) {
            sql.append(" AND rt.id=:type");parameters.addValue("type",request.maLoaiPhong());
        }
        if(request.tongGiaToiThieu()!=null) { sql.append(" AND stock.per_room*q.wanted>=:minimum");parameters.addValue("minimum",request.tongGiaToiThieu()); }
        if(request.tongGiaToiDa()!=null) { sql.append(" AND stock.per_room*q.wanted<=:maximum");parameters.addValue("maximum",request.tongGiaToiDa()); }
        for(int i=0;i<request.tienNghi().size();i++) {
            sql.append(" AND strpos(lower(coalesce(rt.amenities,'')),lower(:amenity").append(i).append("))>0");
            parameters.addValue("amenity"+i,request.tienNghi().get(i).trim());
        }
        if(request.huongNhin()!=null && !request.huongNhin().isBlank()) {
            sql.append(" AND strpos(lower(coalesce(rt.view_description,'')),lower(:view))>0");
            parameters.addValue("view",request.huongNhin().trim());
        }
        sql.append(" ORDER BY stock.per_room*q.wanted,rt.id");
        return jdbc.query(sql.toString(),parameters,(rs,row) -> {
            Object[] rates=(Object[])rs.getArray("prices").getArray();
            var prices=new ArrayList<RoomOffer.NightPrice>(rates.length);
            for(int i=0;i<rates.length;i++) prices.add(new RoomOffer.NightPrice(request.ngayNhan().plusDays(i),(BigDecimal)rates[i]));
            return new RoomOffer(rs.getLong("id"),rs.getString("name"),rs.getInt("rooms"),rs.getBigDecimal("base_price"),
                    rs.getInt("capacity"),rs.getInt("wanted"),rs.getInt("nights"),
                    rs.getBigDecimal("per_room").multiply(BigDecimal.valueOf(rs.getInt("wanted"))),prices,
                    rs.getLong("branch_id"),rs.getString("branch_name"));
        });
    }
}
