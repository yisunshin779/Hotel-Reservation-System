package com.Hotel.Module_KhuyenMai.entity;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

public record Promotion(long id,PromotionData data,Status status,long uses,long historicalUses,long version) {
    public enum Status { ACTIVE, SUSPENDED }
    public boolean isUsed(){return historicalUses>0;}
    public boolean canEditDiscount(){return !isUsed();}
    private static boolean moneyEquals(BigDecimal a,BigDecimal b){return a==null?b==null:b!=null&&a.compareTo(b)==0;}
    /** Used promotions may change only their validity window and total use limit, per UC25. */
    public Set<String> forbiddenChanges(PromotionData next){
        if(!isUsed())return Set.of();
        var fields=new LinkedHashSet<String>();
        if(!data.code().equals(next.code()))fields.add("code");
        if(!data.name().equals(next.name()))fields.add("name");
        if(data.kind()!=next.kind())fields.add("kind");
        if(!moneyEquals(data.amount(),next.amount()))fields.add("amount");
        if(!moneyEquals(data.maxDiscount(),next.maxDiscount()))fields.add("maxDiscount");
        if(!Objects.equals(data.perCustomerLimit(),next.perCustomerLimit()))fields.add("perCustomerLimit");
        var before=data.condition();var after=next.condition();
        if(!moneyEquals(before.minOrder(),after.minOrder()))fields.add("condition.minOrder");
        if(!Objects.equals(before.minNights(),after.minNights()))fields.add("condition.minNights");
        if(!before.roomTypeIds().equals(after.roomTypeIds()))fields.add("condition.roomTypeIds");
        if(!Objects.equals(before.customerScope(),after.customerScope()))fields.add("condition.customerScope");
        return fields;
    }
}
