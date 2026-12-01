package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.WalkInCustomerRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** UC14: lookup does not create a Customer or a UserAccount. */
@Service
public class CustomerService {
    private final WalkInCustomerRepository customers;
    private final ManagementIdentityRepository identities;
    public CustomerService(WalkInCustomerRepository customers,ManagementIdentityRepository identities){this.customers=customers;this.identities=identities;}
    public ManagementIdentityRepository.Operator receptionist(String email,Session session){
        var actor=identities.requireReservationOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
        if(!"RECEPTIONIST".equals(actor.role()))throw new BookingReadException(403,"RECEPTIONIST_REQUIRED","UC14 requires reception staff of an active branch.");
        return actor;
    }
    @Transactional
    public List<WalkInBooking.Customer> findByPhoneOrEmail(String email,Session session,String phone,String contactEmail){
        receptionist(email,session);phone=WalkInBooking.clean(phone);contactEmail=WalkInBooking.clean(contactEmail);
        if(phone==null&&contactEmail==null)throw new IllegalArgumentException("A phone number or email is required.");
        return customers.findByPhoneOrEmail(phone,contactEmail);
    }
    public WalkInBooking.Customer existing(long id,boolean lock){return customers.customer(id,lock);}
    @Transactional(propagation=Propagation.MANDATORY)
    public WalkInBooking.Customer createGuestCustomer(WalkInBooking.NewGuest guest){guest.validate();return customers.createGuestCustomer(guest);}
}
