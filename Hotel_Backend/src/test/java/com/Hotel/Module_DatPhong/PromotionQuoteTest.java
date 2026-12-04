package com.Hotel.Module_DatPhong;

import com.Hotel.Module_DatPhong.entity.PromotionQuote;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PromotionQuoteTest {
    private static final Instant NOW=Instant.parse("2026-12-01T00:00:00Z");
    private static BigDecimal n(String value){return new BigDecimal(value);}
    private PromotionQuote.Policy policy(String kind,String amount,String cap,long used,long customerUsed,Set<Long> types) {
        return new PromotionQuote.Policy(1,"TEST",kind,n(amount),cap==null?null:n(cap),n("100"),2,
                NOW.minusSeconds(60),NOW.plusSeconds(60),5L,1L,true,used,customerUsed,types);
    }
    @Test void percentRoundsThenCapsWithoutMakingTheTotalNegative() {
        var result=PromotionQuote.evaluate(policy("PERCENT","33.33","50",0,0,Set.of()),n("200"),2,Set.of(1L),NOW);
        assertTrue(result.valid());assertEquals(n("50"),result.discount());assertEquals(n("150"),result.total());
        result=PromotionQuote.evaluate(policy("FIXED","300",null,0,0,Set.of()),n("200"),2,Set.of(1L),NOW);
        assertEquals(0,result.total().signum());assertEquals(n("200"),result.discount());
    }
    @Test void rejectedCodesAlwaysLeaveTheUndiscountedPrice() {
        var cases=java.util.List.of(
                PromotionQuote.evaluate(null,n("200"),2,Set.of(1L),NOW),
                PromotionQuote.evaluate(policy("FIXED","20",null,5,0,Set.of()),n("200"),2,Set.of(1L),NOW),
                PromotionQuote.evaluate(policy("FIXED","20",null,0,1,Set.of()),n("200"),2,Set.of(1L),NOW),
                PromotionQuote.evaluate(policy("FIXED","20",null,0,0,Set.of()),n("99"),2,Set.of(1L),NOW),
                PromotionQuote.evaluate(policy("FIXED","20",null,0,0,Set.of()),n("200"),1,Set.of(1L),NOW),
                PromotionQuote.evaluate(policy("FIXED","20",null,0,0,Set.of(1L)),n("200"),2,Set.of(1L,2L),NOW));
        for(var result:cases){assertFalse(result.valid());assertEquals(0,result.discount().signum());}
        assertEquals("PROMOTION_NOT_FOUND",cases.get(0).code());
        assertEquals("PROMOTION_MIN_ORDER",cases.get(3).code());
        assertEquals("PROMOTION_ROOM_TYPE",cases.get(5).code());
        assertEquals(n("99"),cases.get(3).total());
    }
    @Test void validityIncludesBothTimeBoundariesAndRequiresAllSelectedTypes() {
        var policy=policy("FIXED","20",null,0,0,Set.of(1L,2L));
        assertTrue(PromotionQuote.evaluate(policy,n("200"),2,Set.of(1L,2L),policy.startsAt()).valid());
        assertTrue(PromotionQuote.evaluate(policy,n("200"),2,Set.of(2L),policy.endsAt()).valid());
        assertEquals("PROMOTION_NOT_STARTED",PromotionQuote.evaluate(policy,n("200"),2,Set.of(1L),policy.startsAt().minusNanos(1)).code());
        assertEquals("PROMOTION_EXPIRED",PromotionQuote.evaluate(policy,n("200"),2,Set.of(1L),policy.endsAt().plusNanos(1)).code());
    }
    @Test void removingCodeRestoresTheBasePrice() {
        var result=PromotionQuote.none(n("123.45"));
        assertTrue(result.valid());assertEquals(n("123.45"),result.total());assertEquals(0,result.discount().signum());
    }
}
