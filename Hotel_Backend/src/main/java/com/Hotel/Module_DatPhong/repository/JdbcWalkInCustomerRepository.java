package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.entity.WalkInBooking.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcWalkInCustomerRepository implements WalkInCustomerRepository {
    private final JdbcTemplate jdbc;
    public JdbcWalkInCustomerRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private final org.springframework.jdbc.core.RowMapper<Customer> mapper=(rs,row)->new Customer(rs.getLong("id"),rs.getString("full_name"),rs.getString("email"),rs.getString("phone"));
    public List<Customer> findByPhoneOrEmail(String phone,String email){
        return jdbc.query("""
            SELECT id,full_name,email,phone FROM hotel.customers WHERE deleted_at IS NULL AND
              ((?::text IS NOT NULL AND regexp_replace(phone,'[^0-9+]','','g')=regexp_replace(?,'[^0-9+]','','g'))
                OR (?::text IS NOT NULL AND lower(email)=lower(?))) ORDER BY full_name,id
            """,mapper,phone,phone,email,email);
    }
    public Customer customer(long id,boolean lock){
        return jdbc.query("SELECT id,full_name,email,phone FROM hotel.customers WHERE id=? AND deleted_at IS NULL"+(lock?" FOR NO KEY UPDATE":""),mapper,id)
            .stream().findFirst().orElseThrow(()->new BookingReadException(404,"CUSTOMER_NOT_FOUND","Customer is unavailable."));
    }
    public Customer createGuestCustomer(NewGuest guest){
        long id=jdbc.queryForObject("INSERT INTO hotel.customers(full_name,email,phone,identity_document) VALUES(?,?,?,?) RETURNING id",Long.class,
            guest.fullName(),guest.email(),guest.phone(),guest.identityDocument());
        return new Customer(id,guest.fullName(),guest.email(),guest.phone());
    }
}
