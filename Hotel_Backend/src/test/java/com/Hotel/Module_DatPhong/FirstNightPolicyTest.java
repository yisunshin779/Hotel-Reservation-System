package com.Hotel.Module_DatPhong;

import com.Hotel.Module_DatPhong.entity.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FirstNightPolicyTest {
    private final NoShowPolicy policy=new FirstNightPolicy();
    @Test void feeUsesBookedFirstNightForEveryReservedRoom(){
        assertEquals(new BigDecimal("500.00"),policy.calculateFee(List.of(
                new NoShowPolicy.BookedNight(1,2,new BigDecimal("100.00")),new NoShowPolicy.BookedNight(2,1,new BigDecimal("300.00")))));
    }
    @Test void zeroPriceIsValidButMissingOrInvalidSnapshotsAreNot(){
        assertEquals(0,policy.calculateFee(List.of(new NoShowPolicy.BookedNight(1,1,BigDecimal.ZERO))).signum());
        assertThrows(IllegalArgumentException.class,()->policy.calculateFee(List.of()));
        assertThrows(IllegalArgumentException.class,()->policy.calculateFee(List.of(new NoShowPolicy.BookedNight(1,0,BigDecimal.ONE))));
        assertThrows(IllegalArgumentException.class,()->policy.calculateFee(List.of(new NoShowPolicy.BookedNight(1,1,new BigDecimal("-1")))));
    }
}
