package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.WalkInBooking.*;
import com.Hotel.Module_NhatKy.repository.AuditRequestMetadata;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcWalkInBookingRepository implements WalkInBookingRepository {
    private final JdbcTemplate jdbc;private final ObjectMapper json;
    public JdbcWalkInBookingRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public Optional<Replay> lockAndReplay(long actor,UUID key){
        jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?,7214))",key.toString());
        return jdbc.query("""
            SELECT after_data->>'requestHash',after_data->'receipt' AS receipt,(after_data->>'branchId')::bigint,actor_id FROM hotel.audit_logs
            WHERE action='WALK_IN_CONFIRMED' AND after_data->>'requestId'=?
            """,(rs,row)->{
                if(rs.getLong(4)!=actor)throw new com.Hotel.Module_DatPhong.entity.BookingReadException(409,"WALK_IN_REQUEST_CONFLICT","Request key belongs to another operator.");
                try{return new Replay(rs.getString(1),json.readValue(rs.getString(2),Receipt.class),rs.getLong(3));}
                catch(JsonProcessingException ex){throw new java.io.UncheckedIOException(ex);}},key.toString()).stream().findFirst();
    }
    public void complete(long actor,long branch,UUID key,String fingerprint,Receipt receipt){
        try{
            jdbc.update("""
                INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,after_data,ip)
                VALUES(?,'WALK_IN_CONFIRMED','reservations',?,
                  jsonb_build_object('branchId',?::bigint,'requestId',?::text,'requestHash',?::text,'receipt',?::jsonb),?::inet)
                """,actor,receipt.reservationId(),branch,key.toString(),fingerprint,json.writeValueAsString(receipt),AuditRequestMetadata.remoteAddress());
        }catch(JsonProcessingException ex){throw new java.io.UncheckedIOException(ex);}
    }
}
