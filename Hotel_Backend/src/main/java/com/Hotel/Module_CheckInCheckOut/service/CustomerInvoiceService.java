package com.Hotel.Module_CheckInCheckOut.service;

import com.Hotel.Module_CheckInCheckOut.entity.Invoice;
import com.Hotel.Module_CheckInCheckOut.entity.StayException;
import com.Hotel.Module_CheckInCheckOut.repository.StayRepository;
import com.Hotel.Module_DatPhong.repository.GuestReservationRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerInvoiceService {
    private final GuestReservationRepository bookings;
    private final StayRepository stays;
    public CustomerInvoiceService(GuestReservationRepository bookings,StayRepository stays){this.bookings=bookings;this.stays=stays;}

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Invoice get(Session session,String code){
        if(session==null)throw new StayException(401,"AUTHENTICATION_REQUIRED","Please sign in.");
        long customer=bookings.customer(session.accountId(),session.version()==null?0:session.version())
            .orElseThrow(()->new StayException(403,"CUSTOMER_PROFILE_REQUIRED","Customer access is unavailable."));
        var detail=bookings.detail(customer,code);
        if(!"CHECKED_OUT".equals(detail.reservation().status()))
            throw StayException.conflict("INVOICE_NOT_CLOSED","The invoice is available after checkout.");
        return stays.invoice(detail.reservation().reservationId());
    }
}
