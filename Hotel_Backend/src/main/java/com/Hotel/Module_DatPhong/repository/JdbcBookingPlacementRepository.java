package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcBookingPlacementRepository implements BookingPlacementRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    public JdbcBookingPlacementRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(JsonProcessingException ex){throw new java.io.UncheckedIOException(ex);}}
    public Customer customer(UUID account,int version,boolean lock){
        return jdbc.query("""
                SELECT c.id,c.user_id,c.full_name,c.email,c.phone FROM hotel.account a
                JOIN hotel.account_user_links l ON l.account_id=a.id JOIN hotel.users u ON u.id=l.user_id
                JOIN hotel.customers c ON c.user_id=u.id WHERE a.id=? AND a.token_version=? AND a.trang_thai='DA_KICH_HOAT'
                AND u.active AND u.deleted_at IS NULL AND c.deleted_at IS NULL
                AND (u.locked_until IS NULL OR u.locked_until<=clock_timestamp())
                """+(lock?" FOR SHARE OF a,l,u FOR NO KEY UPDATE OF c":""),
                (rs,row)->new Customer(rs.getLong(1),rs.getLong(2),new BookingPlacement.Guest(rs.getString(3),rs.getString(4),rs.getString(5))),account,version)
                .stream().findFirst().orElseThrow(()->new BookingReadException(403,"CUSTOMER_PROFILE_REQUIRED","Phiên hoặc hồ sơ khách không hợp lệ."));
    }
    public Optional<Replay> replay(long customer,UUID key){
        return jdbc.query("SELECT request_kind,confirmation_hash,confirmation_response::text FROM hotel.booking_hold_requests WHERE customer_id=? AND request_id=?",
                (rs,row)->{try{return new Replay(rs.getString(1),rs.getString(2),rs.getString(3)==null?null:json.readValue(rs.getString(3),BookingPlacement.Receipt.class));}
                    catch(JsonProcessingException ex){throw new java.io.UncheckedIOException(ex);}},customer,key).stream().findFirst();
    }
    public BookingPlacement.Receipt recordConfirmation(Customer customer,BookingPlacement.Request request,UUID key,String hash,BookingPlacement.Receipt receipt){
        long id=receipt.reservationId();
        jdbc.update("""
                INSERT INTO hotel.booking_hold_requests(customer_id,request_id,reservation_id,request_kind,confirmation_hash,confirmation_response)
                VALUES(?,?,?,'CONFIRM',?,?::jsonb)
                """,customer.id(),key,id,hash,encode(receipt));
        jdbc.update("INSERT INTO hotel.audit_logs(actor_id,action,entity_name,entity_id,after_data,ip) VALUES(?,'CUSTOMER_BOOKING_CONFIRMED','reservations',?,jsonb_build_object('requestId',?::text,'paymentMode',?::text),?::inet)",
                customer.userId(),id,key.toString(),request.paymentMode().name(),com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
        return receipt;
    }
}
