package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.entity.WalkInBooking.*;
import com.Hotel.Module_DatPhong.repository.WalkInBookingRepository;
import com.Hotel.Module_Payment.service.PaymentService;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** UC14 transaction coordinator; price/inventory and collection remain UC07/UC08 responsibilities. */
@Service
public class WalkInBookingService {
    private final CustomerService customers;private final SharedBookingService shared;
    private final WalkInBookingRepository requests;private final PaymentService payments;private final ObjectMapper json;
    public WalkInBookingService(CustomerService customers,SharedBookingService shared,WalkInBookingRepository requests,PaymentService payments,ObjectMapper json){
        this.customers=customers;this.shared=shared;this.requests=requests;this.payments=payments;this.json=json;
    }
    private record Prepared(BookingPlacement.Request booking,Customer customer,NewGuest pending){}
    private Prepared prepare(Request input,long branch,boolean lock){
        if(input==null||input.draft()==null || (input.customerId()==null)==(input.newGuest()==null))
            throw new IllegalArgumentException("Select an existing Customer or provide new guest details.");
        var d=input.draft();if(d.branchId()!=0 && d.branchId()!=branch)throw new BookingReadException(403,"BRANCH_FORBIDDEN","Walk-in is limited to your branch.");
        Customer existing=input.customerId()==null?null:customers.existing(input.customerId(),lock);
        NewGuest pending=input.newGuest()==null?null:input.newGuest().normalized();if(pending!=null)pending.validate();
        var contact=input.contact()!=null?input.contact():existing!=null?existing.contact():pending.contact();
        var draft=new BookingPlacement.Draft(branch,d.checkIn()==null?shared.today(branch):d.checkIn(),d.checkOut(),d.guestCount(),d.items());
        BookingPlacement.Request normalized;
        try{normalized=shared.normalize(new BookingPlacement.Request(draft,contact,input.specialRequests(),input.promotionCode(),input.paymentMode()),false);}
        catch(BookingValidationException invalid){var errors=new java.util.LinkedHashMap<String,String>();invalid.errors().forEach((key,value)->errors.put(key.replace("guest.","contact."),value));throw new BookingValidationException(errors);}
        return new Prepared(normalized,existing,pending);
    }
    private String hash(Object value){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}
        catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}}
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public BookingPlacement.Quote preview(String email,Session session,Request input){
        var actor=customers.receptionist(email,session);var p=prepare(input,actor.branchId(),false);
        return shared.quote(p.booking(),p.customer()==null?0:p.customer().id(),false);
    }
    private BigDecimal collection(Request request,BookingPlacement.Quote quote){
        BigDecimal amount=request.amountCollected()==null?BigDecimal.ZERO:request.amountCollected();
        if(amount.signum()<0||amount.scale()>2||amount.precision()>14||amount.compareTo(quote.total())>0)
            throw new BookingReadException(400,"INVALID_COLLECTION","Collected amount is invalid or exceeds the room price.");
        if(request.paymentMode()==BookingPlacement.PaymentMode.PAY_AT_HOTEL && amount.signum()!=0)
            throw new BookingReadException(400,"INVALID_COLLECTION","Choose deposit or full payment to record collection.");
        if(request.paymentMode()!=BookingPlacement.PaymentMode.PAY_AT_HOTEL && amount.compareTo(quote.plannedAmount())<0)
            throw new BookingReadException(400,"COLLECTION_REQUIRED","Collection must meet the selected deposit or full payment amount.");
        return amount;
    }
    @Transactional
    public Receipt confirm(String email,Session session,Request input,UUID key,String token,String ip){
        var actor=customers.receptionist(email,session);
        if(input==null||key==null||token==null||!token.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Request key and preview quote are required.");
        String fingerprint=hash(Arrays.asList(input,token));var replay=requests.lockAndReplay(actor.id(),key);
        if(replay.isPresent()){
            if(!fingerprint.equals(replay.get().fingerprint()))throw new BookingReadException(409,"WALK_IN_REQUEST_CONFLICT","Request key was used for different walk-in data.");
            // Permissions are current; the frozen receipt cannot cross a changed branch assignment.
            if(replay.get().branchId()!=actor.branchId() || input.draft()==null || (input.draft().branchId()!=0 && input.draft().branchId()!=actor.branchId()))
                throw new BookingReadException(403,"BRANCH_FORBIDDEN","Walk-in is outside your branch.");
            return replay.get().receipt();
        }
        var p=prepare(input,actor.branchId(),true);var quote=shared.quote(p.booking(),p.customer()==null?0:p.customer().id(),true);
        if(!quote.promotion().valid())throw new BookingReadException(409,quote.promotion().code(),quote.promotion().message());
        if(!token.equals(quote.quoteToken()))throw new BookingReadException(409,"BOOKING_QUOTE_CHANGED","Price or policy changed; preview again.");
        BigDecimal amount=collection(input,quote);
        Customer customer=p.customer()!=null?p.customer():customers.createGuestCustomer(p.pending());
        var booking=shared.create(customer.id(),p.booking(),quote,"WALK_IN",true);
        Long paymentId=null;
        if(amount.signum()>0)paymentId=payments.recordCollectedPayment(booking.code(),amount,input.method(),"walkin:"+booking.reservationId()+":"+key,
            input.received(),true,email,session,ip).paymentId();
        var receipt=new Receipt(booking.reservationId(),booking.code(),customer.id(),"CONFIRMED",quote.total(),amount,paymentId,
            input.checkInNow()?"/api/reservations/"+booking.reservationId()+"/checkin/available-rooms":null);
        requests.complete(actor.id(),actor.branchId(),key,fingerprint,receipt);
        return receipt;
    }
}
