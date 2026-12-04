package com.Hotel.Module_DatPhong;

import com.Hotel.Module_DatPhong.entity.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CancellationQuoteTest {
    private static final Instant CHECKIN = Instant.parse("2026-12-10T07:00:00Z"); // 14:00 in Vietnam
    private static BigDecimal money(String value) { return new BigDecimal(value); }
    private static CancellationQuote.Line line(String subtotal, int hours, String percent) {
        return new CancellationQuote.Line(money(subtotal), new CancellationPolicy(hours, money(percent)));
    }
    private CancellationQuote quote(List<CancellationQuote.Line> lines, Instant now, String paid, String done, String pending) {
        return CancellationQuote.calculate(money("900.00"), lines, CHECKIN, now, money(paid), money(done), money(pending));
    }
    @Test void freeWindowIncludesExactDeadlineAndBecomesLateImmediatelyAfter() {
        var lines = List.of(line("1000", 48, "50"));
        var deadline = CHECKIN.minusSeconds(48 * 3600);
        assertEquals(money("0.00"), quote(lines, deadline, "900", "0", "0").fee());
        assertEquals(money("450.00"), quote(lines, deadline.plusNanos(1), "900", "0", "0").fee());
    }
    @Test void differentBookedPoliciesApplyToTheirProportionalDiscountedRoomCost() {
        var result = quote(List.of(line("300", 48, "50"), line("700", 24, "100")),
                CHECKIN.minusSeconds(36 * 3600), "900", "0", "0");
        assertEquals(money("135.00"), result.fee());
        assertEquals(money("765.00"), result.newRefund());
    }
    @Test void feeRetainsAtMostWhatWasActuallyCollectedAndNeverCreatesNegativeRefund() {
        var result = quote(List.of(line("1000", 0, "100")), CHECKIN.plusSeconds(1), "270", "0", "0");
        assertEquals(money("900.00"), result.fee());
        assertEquals(0, money("270").compareTo(result.retained()));
        assertEquals(0, result.newRefund().signum());
    }
    @Test void existingPendingAndCompletedRefundsAreSubtractedOnce() {
        var result = quote(List.of(line("1000", 48, "50")), CHECKIN, "900", "100", "150");
        assertEquals(money("450.00"), result.refundTotal());
        assertEquals(money("200.00"), result.newRefund());
        var conflict = assertThrows(BookingReadException.class,
                () -> quote(List.of(line("1000", 48, "100")), CHECKIN, "900", "100", "0"));
        assertEquals("CANCELLATION_REFUND_CONFLICT", conflict.code());
    }
    @Test void paidBookingRequiresEveryBookedPolicyButUnpaidHoldDoesNotInventOne() {
        var lines = List.of(new CancellationQuote.Line(money("1000"), null));
        var exception = assertThrows(BookingReadException.class, () -> quote(lines, CHECKIN, "270", "0", "0"));
        assertEquals("CANCELLATION_POLICY_REQUIRED", exception.code());
        assertEquals(0, quote(lines, CHECKIN, "0", "0", "0").fee().signum());
    }
    @Test void waiverKeepsOriginalPolicyFeeButRefundsOnlyUnallocatedCollections(){
        var result=CancellationQuote.assess(money("900"),List.of(line("1000",48,"100")),CHECKIN,CHECKIN,
            money("900"),money("100"),money("150"),true);
        assertEquals(money("900.00"),result.policyFee());assertEquals(money("0.00"),result.quote().fee());
        assertEquals(0,result.quote().retained().signum());assertEquals(0,money("900").compareTo(result.quote().refundTotal()));
        assertEquals(0,money("650").compareTo(result.quote().newRefund()));
        assertThrows(BookingReadException.class,()->quote(List.of(line("1000",48,"100")),CHECKIN,"900","100","150"));
    }
    @Test void waiverDoesNotInventMissingPoliciesOrAllowRefundsBeyondPaidMoney(){
        var missing=List.of(new CancellationQuote.Line(money("1000"),null));
        assertEquals("CANCELLATION_POLICY_REQUIRED",assertThrows(BookingReadException.class,()->CancellationQuote.assess(
            money("900"),missing,CHECKIN,CHECKIN,money("900"),money("0"),money("0"),true)).code());
        assertThrows(IllegalArgumentException.class,()->CancellationQuote.assess(money("900"),List.of(line("1000",48,"100")),
            CHECKIN,CHECKIN,money("900"),money("901"),money("0"),true));
    }
    @Test void combinedFeeRoundsOnceAndFullyDiscountedRoomsCostZero() {
        var result = CancellationQuote.calculate(money("1.00"), List.of(line("1", 0, "33.33"), line("2", 0, "50")),
                CHECKIN, CHECKIN.plusSeconds(1), money("1"), money("0"), money("0"));
        assertEquals(money("0.44"), result.fee());
        assertEquals(money("0.56"), result.newRefund());
        var free = CancellationQuote.calculate(money("0"), List.of(line("1000", 0, "100")),
                CHECKIN, CHECKIN.plusSeconds(1), money("10"), money("0"), money("0"));
        assertEquals(money("0.00"), free.fee());
        assertEquals(0, money("10").compareTo(free.newRefund()));
    }
}
