package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.*;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class BookingPlacementService {
    private final BookingPlacementRepository repository;
    private final SharedBookingService shared;
    private final ObjectMapper json;
    public BookingPlacementService(BookingPlacementRepository repository,SharedBookingService shared,ObjectMapper json){
        this.repository=repository;this.shared=shared;this.json=json;
    }
    private BookingPlacement.Request normalize(BookingPlacement.Request input){return shared.normalize(input,true);}
    private BookingPlacementRepository.Customer customer(JwtTokenProvider.Session session,boolean lock){
        if(session==null)throw new BookingReadException(401,"AUTHENTICATION_REQUIRED","Vui lòng đăng nhập.");
        return repository.customer(session.accountId(),session.version()==null?0:session.version(),lock);
    }
    private String hash(Object value){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}
        catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public BookingPlacement.Quote preview(JwtTokenProvider.Session session,BookingPlacement.Request input){var request=normalize(input);return shared.quote(request,customer(session,false).id(),false);}
    @Transactional
    public BookingPlacement.Receipt confirm(JwtTokenProvider.Session session,BookingPlacement.Request input,UUID key,String token){
        var request=normalize(input);if(key==null || token==null || !token.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Cần khóa yêu cầu và báo giá đã xem.");
        var customer=customer(session,true);String fingerprint=hash(List.of(request,token));
        var replay=repository.replay(customer.id(),key);
        if(replay.isPresent()){
            if(!"CONFIRM".equals(replay.get().kind()) || !fingerprint.equals(replay.get().hash()))throw new BookingReadException(409,"BOOKING_REQUEST_CONFLICT","Khóa đã dùng cho yêu cầu khác.");
            return replay.get().receipt();
        }
        var quote=shared.quote(request,customer.id(),true);
        if(!quote.promotion().valid())throw new BookingReadException(409,quote.promotion().code(),quote.promotion().message());
        if(!quote.quoteToken().equals(token))throw new BookingReadException(409,"BOOKING_QUOTE_CHANGED","Báo giá đã thay đổi; vui lòng xem lại trước khi xác nhận.");
        boolean zeroTotal=quote.total().signum()==0;
        var receipt=shared.create(customer.id(),request,quote,"ONLINE",request.paymentMode()==BookingPlacement.PaymentMode.PAY_AT_HOTEL||zeroTotal);
        return repository.recordConfirmation(customer,request,key,fingerprint,receipt);
    }
}
