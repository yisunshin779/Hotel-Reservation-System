package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Set;

/** UC07 pricing rules. Preview and confirmation use the same domain calculation. */
public record PromotionQuote(boolean valid,String code,String message,BigDecimal discount,BigDecimal total) {
    public record Policy(long id,String code,String kind,BigDecimal amount,BigDecimal maxDiscount,BigDecimal minOrder,
            int minNights,Instant startsAt,Instant endsAt,Long maxUses,Long perCustomerLimit,boolean active,
            long uses,long customerUses,String customerScope,boolean customerEligible,Set<Long> roomTypes) {
        public Policy(long id,String code,String kind,BigDecimal amount,BigDecimal maxDiscount,BigDecimal minOrder,
                int minNights,Instant startsAt,Instant endsAt,Long maxUses,Long perCustomerLimit,boolean active,
                long uses,long customerUses,Set<Long> roomTypes){
            this(id,code,kind,amount,maxDiscount,minOrder,minNights,startsAt,endsAt,maxUses,perCustomerLimit,active,
                    uses,customerUses,"ALL_CUSTOMERS",true,roomTypes);
        }
    }
    public static PromotionQuote evaluate(Policy policy,BigDecimal subtotal,int nights,Set<Long> selected,Instant now) {
        if(policy==null)return invalid("PROMOTION_NOT_FOUND","Mã khuyến mãi không tồn tại.",subtotal);
        if(!policy.active())return invalid("PROMOTION_INACTIVE","Mã khuyến mãi đang ngừng áp dụng.",subtotal);
        if(now.isBefore(policy.startsAt()))return invalid("PROMOTION_NOT_STARTED","Mã khuyến mãi chưa đến thời gian áp dụng.",subtotal);
        if(now.isAfter(policy.endsAt()))return invalid("PROMOTION_EXPIRED","Mã khuyến mãi đã hết hạn.",subtotal);
        if((policy.maxUses()!=null && policy.uses()>=policy.maxUses())
                || (policy.perCustomerLimit()!=null && policy.customerUses()>=policy.perCustomerLimit()))
            return invalid("PROMOTION_LIMIT_REACHED","Mã khuyến mãi đã hết lượt sử dụng phù hợp với khách.",subtotal);
        if(subtotal.compareTo(policy.minOrder())<0)return invalid("PROMOTION_MIN_ORDER","Giá trị đơn chưa đạt mức tối thiểu của mã.",subtotal);
        if(nights<policy.minNights())return invalid("PROMOTION_MIN_NIGHTS","Số đêm chưa đạt điều kiện của mã.",subtotal);
        if(!policy.roomTypes().isEmpty() && !policy.roomTypes().containsAll(selected))
            return invalid("PROMOTION_ROOM_TYPE","Mã không áp dụng cho tất cả loại phòng đã chọn.",subtotal);
        if(!policy.customerEligible())return invalid("PROMOTION_CUSTOMER_SCOPE","Customer is outside this promotion audience.",subtotal);
        var discount="PERCENT".equals(policy.kind())?subtotal.multiply(policy.amount()).divide(new BigDecimal("100"),2,RoundingMode.HALF_UP):policy.amount();
        if(policy.maxDiscount()!=null)discount=discount.min(policy.maxDiscount());
        discount=discount.min(subtotal);
        return new PromotionQuote(true,"PROMOTION_APPLIED","Đã áp dụng mã khuyến mãi.",discount,subtotal.subtract(discount));
    }
    public static PromotionQuote none(BigDecimal subtotal){return new PromotionQuote(true,"NO_PROMOTION","Chưa áp dụng mã khuyến mãi.",BigDecimal.ZERO,subtotal);}
    private static PromotionQuote invalid(String code,String message,BigDecimal subtotal){return new PromotionQuote(false,code,message,BigDecimal.ZERO,subtotal);}
}
