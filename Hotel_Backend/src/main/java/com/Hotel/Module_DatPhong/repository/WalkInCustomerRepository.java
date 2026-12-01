package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.WalkInBooking.*;
import java.util.List;

public interface WalkInCustomerRepository {
    List<Customer> findByPhoneOrEmail(String phone,String email);
    Customer customer(long id,boolean lock);
    Customer createGuestCustomer(NewGuest guest);
}
