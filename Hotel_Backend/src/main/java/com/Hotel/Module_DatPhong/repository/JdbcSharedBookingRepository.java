package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Shared SQL adapter; both booking entry points call hotel.make_reservation under the same locks. */
@Repository
public class JdbcSharedBookingRepository implements SharedBookingRepository {
    private final JdbcTemplate jdbc;
    private final PromotionRepository promotions;
    private final ObjectMapper json;
    public JdbcSharedBookingRepository(JdbcTemplate jdbc,PromotionRepository promotions,ObjectMapper json){this.jdbc=jdbc;this.promotions=promotions;this.json=json;}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(JsonProcessingException ex){throw new java.io.UncheckedIOException(ex);}}
    public LocalDate today(long branch){return promotions.today(branch);}
    public Instant now(){return jdbc.queryForObject("SELECT clock_timestamp()",java.sql.Timestamp.class).toInstant();}
    public void lockTypes(List<BookingPlacement.Item> items){
        items.stream().map(BookingPlacement.Item::roomTypeId).sorted().forEach(id->jdbc.query("SELECT pg_advisory_xact_lock(7101,?::integer)",rs->{},id));
    }
    public Optional<PromotionQuote.Policy> promotion(String code,long customer,boolean lock){return promotions.find(code,customer,lock);}
    public CancellationPolicy policy(long type){return jdbc.query("SELECT free_before_hours,late_fee_percent FROM hotel.room_cancellation_policies WHERE room_type_id=?",
            (rs,row)->new CancellationPolicy(rs.getInt(1),rs.getBigDecimal(2)),type).stream().findFirst().orElse(null);}
    public BookingPlacement.Receipt create(long customer,BookingPlacement.Request request,BookingPlacement.Quote quote,String channel,boolean confirmed){
        var draft=request.draft();String code=UUID.randomUUID().toString();
        var items=draft.items().stream().map(item->Map.of("room_type_id",item.roomTypeId(),"quantity",item.quantity())).toList();
        boolean later=confirmed;
        long id=jdbc.queryForObject("SELECT hotel.make_reservation(?,?,?,?,?::jsonb,?,?,?,?)",Long.class,
                customer,draft.branchId(),draft.checkIn(),draft.checkOut(),encode(items),code,later,channel,request.promotionCode());
        boolean matches=Boolean.TRUE.equals(jdbc.queryForObject("SELECT quoted_total=? AND room_subtotal=? AND discount_amount=? FROM hotel.reservations WHERE id=?",
                Boolean.class,quote.total(),quote.subtotal(),quote.promotion().discount(),id));
        for(var room:quote.rooms()) {
            for(var night:room.nights())matches &= Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM hotel.reservation_nights n JOIN hotel.reservation_details d ON d.id=n.reservation_detail_id
                    WHERE d.reservation_id=? AND n.room_type_id=? AND n.stay_date=? AND n.quantity=? AND n.nightly_price=?)
                    """,Boolean.class,id,room.roomTypeId(),night.date(),room.quantity(),night.price()));
            matches &= Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM hotel.reservation_details WHERE reservation_id=? AND room_type_id=?
                    AND free_cancel_hours IS NOT DISTINCT FROM ?::integer AND cancellation_fee_percent IS NOT DISTINCT FROM ?::numeric)
                    """,Boolean.class,id,room.roomTypeId(),room.policy()==null?null:room.policy().freeBeforeHours(),room.policy()==null?null:room.policy().lateFeePercent()));
        }
        if(!matches)throw new BookingReadException(409,"BOOKING_QUOTE_CHANGED","Giá hoặc chính sách thay đổi khi chốt; vui lòng xem lại báo giá.");
        jdbc.update("UPDATE hotel.reservations SET guest_count=?,special_requests=?,booking_payment_mode=? WHERE id=?",
                draft.guestCount(),request.specialRequests(),request.paymentMode().name(),id);
        jdbc.update("INSERT INTO hotel.reservation_guest_contacts(reservation_id,full_name,email,phone) VALUES(?,?,?,?)",id,
                request.guest().fullName(),request.guest().email(),request.guest().phone());
        var receipt=jdbc.queryForObject("SELECT status,hold_expires_at FROM hotel.reservations WHERE id=?",(rs,row)->new BookingPlacement.Receipt(id,code,
                rs.getString(1),rs.getTimestamp(2)==null?null:rs.getTimestamp(2).toInstant(),quote,request.guest(),request.specialRequests()),id);
        if(later && request.guest().email()!=null && !request.guest().email().isBlank())
            jdbc.update("INSERT INTO hotel.booking_confirmation_requests(reservation_id,next_attempt_at) VALUES(?,clock_timestamp())",id);
        return receipt;
    }
}