package com.Hotel.Module_GiaPhong.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

public record SeasonalPriceRule(long id,long roomTypeId,PriceRuleData data,RuleStatus status,
        Long replacesRuleId,long version) {
    public enum RuleStatus { ACTIVE, INACTIVE, EXPIRED }
    public record Night(LocalDate date,BigDecimal price,Long ruleId,String ruleName,Integer priority) {}
    public boolean isActiveForDate(LocalDate day){
        return status==RuleStatus.ACTIVE&&!day.isBefore(data.startsOn())&&!day.isAfter(data.endsOn());
    }
    public boolean overlaps(PriceRuleData other){
        return data.priority().equals(other.priority())&&!data.endsOn().isBefore(other.startsOn())&&!other.endsOn().isBefore(data.startsOn());
    }
    /** Same priority overlaps are prohibited; the id tie-break agrees with the existing SQL engine. */
    public static Night calculatePriceForNight(LocalDate day,BigDecimal basePrice,List<SeasonalPriceRule> rules){
        return rules.stream().filter(r->r.isActiveForDate(day))
            .max(Comparator.comparingInt((SeasonalPriceRule r)->r.data().priority()).thenComparingLong(SeasonalPriceRule::id))
            .map(r->new Night(day,r.data().nightlyPrice(),r.id(),r.data().name(),r.data().priority()))
            .orElseGet(()->new Night(day,basePrice,null,null,null));
    }
}
