package com.Hotel.Module_DatPhong;

import com.Hotel.Module_DatPhong.entity.ReservationChange;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReservationChangeTest {
    private static BigDecimal n(String value){return new BigDecimal(value);}
    @Test void discountIsTheBookedAmountCappedAtTheNewSubtotal() {
        var free=ReservationChange.balance(n("40"),n("100"),n("0"),n("0"));
        assertEquals(n("40"),free.discount());assertEquals(0,free.total().signum());
        var next=ReservationChange.balance(n("200"),n("100"),n("0"),n("0"));
        assertEquals(n("100"),next.discount());assertEquals(n("100"),next.total());
    }
    @Test void pendingAndDoneRefundsAreReservedBeforeCalculatingAnotherRefundOrSupplement() {
        var cheaper=ReservationChange.balance(n("100"),n("0"),n("200"),n("40"));
        assertEquals(n("60"),cheaper.refundNew());assertEquals(0,cheaper.balanceDue().signum());
        var increased=ReservationChange.balance(n("200"),n("0"),n("200"),n("100"));
        assertEquals(n("100"),increased.balanceDue());assertEquals(0,increased.refundNew().signum());
    }
    @Test void uncollectedCashCannotBecomeARefund() {
        var balance=ReservationChange.balance(n("100"),n("20"),n("0"),n("0"));
        assertEquals(n("80"),balance.balanceDue());assertEquals(0,balance.refundNew().signum());
    }
    @Test void refundsCannotExceedActualCollections() {
        assertThrows(IllegalArgumentException.class,()->ReservationChange.balance(n("100"),n("0"),n("80"),n("90")));
    }
}
