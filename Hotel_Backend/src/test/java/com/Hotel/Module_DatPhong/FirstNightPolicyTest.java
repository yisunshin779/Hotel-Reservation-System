package com.Hotel.Module_DatPhong;

import com.Hotel.Module_DatPhong.entity.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FirstNightPolicyTest {
    private final NoShowPolicy policy=new FirstNightPolicy();
    private final NoShowPolicy roomType=new RoomTypeNoShowPolicy();
    private static NoShowPolicy.BookedNight night(long type,int quantity,String price){return new NoShowPolicy.BookedNight(type,quantity,new BigDecimal(price));}
    private static NoShowPolicy.BookedLine line(long type,Integer rule,NoShowPolicy.BookedNight... nights){return new NoShowPolicy.BookedLine(type,rule,List.of(nights));}

    @Test void feeUsesBookedFirstNightForEveryReservedRoom(){
        assertEquals(new BigDecimal("500.00"),policy.calculateFee(List.of(
                line(1,null,night(1,2,"100.00"),night(1,2,"900.00")),line(2,null,night(2,1,"300.00")))));
    }
    @Test void zeroPriceIsValidButMissingOrInvalidSnapshotsAreNot(){
        assertEquals(0,policy.calculateFee(List.of(line(1,null,night(1,1,"0")))).signum());
        assertThrows(IllegalArgumentException.class,()->policy.calculateFee(List.of()));
        assertThrows(IllegalArgumentException.class,()->policy.calculateFee(List.of(new NoShowPolicy.BookedLine(1,null,List.of()))));
        assertThrows(IllegalArgumentException.class,()->policy.calculateFee(List.of(line(1,null,night(1,0,"1")))));
        assertThrows(IllegalArgumentException.class,()->policy.calculateFee(List.of(line(1,null,night(1,1,"-1")))));
    }

    /** D-2026-12-03-01: each line is charged its own first N booked nights; lines are added. */
    @Test void roomTypeRuleChargesFirstNNightsPerLineAndAddsLines(){
        var configured=line(1,2,night(1,2,"100.00"),night(1,2,"150.00"),night(1,2,"999.00"));
        var unconfigured=line(2,null,night(2,1,"300.00"),night(2,1,"700.00"),night(2,1,"700.00"));
        // 2 rooms x (100 + 150) + default first night 300
        assertEquals(new BigDecimal("800.00"),roomType.calculateFee(List.of(configured,unconfigured)));
        assertEquals(2,RoomTypeNoShowPolicy.chargedNights(configured));
        assertEquals(1,RoomTypeNoShowPolicy.chargedNights(unconfigured));
    }
    @Test void roomTypeRuleIsCappedAtTheBookedStayAndDefaultsToFirstNight(){
        var shortStay=line(1,5,night(1,1,"100.00"),night(1,1,"120.00"));
        assertEquals(new BigDecimal("220.00"),roomType.calculateFee(List.of(shortStay)));
        assertEquals(2,RoomTypeNoShowPolicy.chargedNights(shortStay));
        // Without any rule the room-type policy is exactly the report's default.
        var lines=List.of(line(1,null,night(1,3,"80.00"),night(1,3,"90.00")),line(2,null,night(2,1,"200.00")));
        assertEquals(policy.calculateFee(lines),roomType.calculateFee(lines));
        // A rule of one night equals the default.
        assertEquals(new BigDecimal("240.00"),roomType.calculateFee(List.of(line(1,1,night(1,3,"80.00"),night(1,3,"90.00")))));
    }
    @Test void roomTypeRuleRejectsInvalidSnapshots(){
        assertThrows(IllegalArgumentException.class,()->roomType.calculateFee(List.of()));
        assertThrows(IllegalArgumentException.class,()->roomType.calculateFee(List.of(line(1,0,night(1,1,"10")))));
        assertThrows(IllegalArgumentException.class,()->roomType.calculateFee(List.of(line(1,2,night(1,1,"10"),night(1,1,"-1")))));
        assertThrows(IllegalArgumentException.class,()->roomType.calculateFee(List.of(new NoShowPolicy.BookedLine(1,2,List.of()))));
    }
}
