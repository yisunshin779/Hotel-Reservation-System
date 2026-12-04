package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** UC14 SharedBookingService: UC07 logic shared for walk-in integration. */
@Service
public class SharedBookingService {
    private final SharedBookingRepository repository;
    private final RoomSearchRepository search;
    private final StayLengthPolicy length;
    private final ObjectMapper json;
    public SharedBookingService(SharedBookingRepository repository,RoomSearchRepository search,StayLengthPolicy length,ObjectMapper json){
        this.repository=repository;this.search=search;this.length=length;this.json=json;
    }
    public BookingPlacement.Request normalize(BookingPlacement.Request input,boolean emailRequired){
        if(input==null || input.draft()==null || input.paymentMode()==null)throw new IllegalArgumentException("Cần thông tin đặt phòng và hình thức thanh toán.");
        var d=input.draft();
        if(d.branchId()<=0 || d.checkIn()==null || d.checkOut()==null || !d.checkIn().isBefore(d.checkOut()) || d.guestCount()<=0
                || d.items()==null || d.items().isEmpty() || d.items().stream().anyMatch(i->i==null || i.roomTypeId()<=0 || i.roomTypeId()>Integer.MAX_VALUE || i.quantity()<=0)
                || d.items().stream().map(BookingPlacement.Item::roomTypeId).distinct().count()!=d.items().size())throw new IllegalArgumentException("Ngày, số người hoặc phòng không hợp lệ.");
        var errors=BookingPlacement.guestErrors(input.guest(),emailRequired);if(!errors.isEmpty())throw new BookingValidationException(errors);
        if(input.specialRequests()!=null && input.specialRequests().length()>2000)throw new IllegalArgumentException("Yêu cầu đặc biệt tối đa 2000 ký tự.");
        String promo=input.promotionCode()==null?null:input.promotionCode().strip();if(promo!=null && promo.isEmpty())promo=null;
        if(promo!=null && promo.length()>40)throw new IllegalArgumentException("Mã khuyến mãi tối đa 40 ký tự.");
        var guest=input.guest();
        return new BookingPlacement.Request(new BookingPlacement.Draft(d.branchId(),d.checkIn(),d.checkOut(),d.guestCount(),
                d.items().stream().sorted(Comparator.comparingLong(BookingPlacement.Item::roomTypeId)).toList()),
                new BookingPlacement.Guest(guest.fullName().strip(),WalkInBooking.clean(guest.email()),guest.phone().strip()),
                input.specialRequests()==null?"":input.specialRequests().strip(),promo,input.paymentMode());
    }
    private String hash(Object value){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}
        catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}}
    public BookingPlacement.Quote quote(BookingPlacement.Request request,long customer,boolean lock){
        var d=request.draft();length.require(d.checkIn(),d.checkOut());
        if(d.checkIn().isBefore(repository.today(d.branchId())))throw new IllegalArgumentException("Ngày nhận không được ở quá khứ của chi nhánh.");
        if(lock)repository.lockTypes(d.items());
        var rooms=new ArrayList<BookingPlacement.Room>();BigDecimal subtotal=BigDecimal.ZERO;long capacity=0;
        for(var item:d.items()){
            var offer=search.search(new RoomSearchCriteria(d.checkIn(),d.checkOut(),1,0,item.quantity(),d.branchId(),item.roomTypeId(),null,null,List.of(),null))
                    .stream().findFirst().orElseThrow(()->new BookingReadException(409,"INSUFFICIENT_INVENTORY","Phòng mới không còn đủ, vui lòng tìm lại."));
            rooms.add(new BookingPlacement.Room(item.roomTypeId(),item.quantity(),offer.available(),offer.total(),offer.prices(),repository.policy(item.roomTypeId())));
            subtotal=subtotal.add(offer.total());capacity+=(long)offer.capacity()*item.quantity();
        }
        if(capacity<d.guestCount())throw new IllegalArgumentException("Số người vượt sức chứa của các phòng.");
        var promotion=request.promotionCode()==null?PromotionQuote.none(subtotal):PromotionQuote.evaluate(repository.promotion(request.promotionCode(),customer,lock).orElse(null),
                subtotal,(int)java.time.temporal.ChronoUnit.DAYS.between(d.checkIn(),d.checkOut()),new HashSet<>(d.items().stream().map(BookingPlacement.Item::roomTypeId).toList()),repository.now());
        var planned=request.paymentMode()==BookingPlacement.PaymentMode.DEPOSIT?com.Hotel.Module_Payment.entity.PaymentPlan.DEPOSIT.amount(promotion.total()):promotion.total();
        // Availability itself is volatile; only selected rooms, nightly prices and policy enter the quote fingerprint.
        String token=hash(Arrays.asList(request,rooms.stream().map(r->Arrays.asList(r.roomTypeId(),r.quantity(),r.subtotal(),r.nights(),r.policy())).toList(),promotion,planned));
        return new BookingPlacement.Quote(d,List.copyOf(rooms),promotion,subtotal,promotion.total(),request.paymentMode(),planned,token);
    }
    public java.time.LocalDate today(long branch){return repository.today(branch);}
    @Transactional(propagation=Propagation.MANDATORY)
    public BookingPlacement.Receipt create(long customer,BookingPlacement.Request request,BookingPlacement.Quote quote,String channel,boolean confirmed){
        return repository.create(customer,request,quote,channel,confirmed);
    }
}