package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.*;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PromotionPreviewService {
    public record Request(BookingPlacement.Draft draft,String promotionCode) {}
    public record Result(BigDecimal subtotal,PromotionQuote promotion) {}
    private final PromotionRepository promotions;
    private final GuestReservationRepository guests;
    private final RoomSearchRepository rooms;
    private final StayLengthPolicy length;
    public PromotionPreviewService(PromotionRepository promotions,GuestReservationRepository guests,RoomSearchRepository rooms,StayLengthPolicy length) {
        this.promotions=promotions;this.guests=guests;this.rooms=rooms;this.length=length;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Result preview(JwtTokenProvider.Session session,Request request) {
        if(session==null)throw new BookingReadException(401,"AUTHENTICATION_REQUIRED","Vui lòng đăng nhập.");
        var draft=request==null?null:request.draft();
        if(draft==null || draft.branchId()<=0 || draft.checkIn()==null || draft.checkOut()==null
                || !draft.checkIn().isBefore(draft.checkOut()) || draft.guestCount()<=0 || draft.items()==null || draft.items().isEmpty())
            throw new IllegalArgumentException("Thông tin kỳ ở và phòng không hợp lệ.");
        length.require(draft.checkIn(),draft.checkOut());
        long customer=guests.customer(session.accountId(),session.version()==null?0:session.version())
                .orElseThrow(()->new BookingReadException(403,"CUSTOMER_PROFILE_REQUIRED","Phiên hoặc hồ sơ khách không hợp lệ."));
        if(draft.checkIn().isBefore(promotions.today(draft.branchId())))throw new IllegalArgumentException("Ngày nhận không được ở quá khứ của chi nhánh.");
        var selected=new HashSet<Long>();BigDecimal subtotal=BigDecimal.ZERO;long capacity=0;
        for(var item:draft.items()) {
            if(item==null || item.roomTypeId()<=0 || item.quantity()<=0 || !selected.add(item.roomTypeId()))
                throw new IllegalArgumentException("Loại phòng và số lượng không hợp lệ hoặc bị lặp.");
            var offer=rooms.search(new RoomSearchCriteria(draft.checkIn(),draft.checkOut(),1,0,item.quantity(),draft.branchId(),
                    item.roomTypeId(),null,null,List.of(),null)).stream().findFirst()
                    .orElseThrow(()->new BookingReadException(409,"ROOM_TYPE_UNAVAILABLE","Phòng đã chọn không còn khả dụng cho kỳ ở."));
            subtotal=subtotal.add(offer.total());capacity+=(long)offer.capacity()*item.quantity();
        }
        if(capacity<draft.guestCount())throw new IllegalArgumentException("Số người vượt sức chứa của các phòng.");
        String code=request.promotionCode()==null?"":request.promotionCode().strip();
        if(code.length()>40)throw new IllegalArgumentException("Mã khuyến mãi tối đa 40 ký tự.");
        var promotion=code.isEmpty()?PromotionQuote.none(subtotal):PromotionQuote.evaluate(promotions.find(code,customer,false).orElse(null),
                subtotal,(int)ChronoUnit.DAYS.between(draft.checkIn(),draft.checkOut()),selected,guests.now());
        return new Result(subtotal,promotion);
    }
}
