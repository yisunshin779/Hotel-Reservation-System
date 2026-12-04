package com.Hotel.Module_HoTro;

import com.Hotel.Module_HoTro.entity.SupportRequest;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SupportRequestTest {
    private final Instant closed=Instant.parse("2026-12-01T10:00:00Z");
    private SupportRequest request(String status,Instant resolved){return new SupportRequest(1,"BOOK","ROOM","Title","Content",status,closed.minusSeconds(60),resolved);}
    @Test void reopenIncludesExactSeventhDayButNotAnInstantLater(){
        var request=request("RESOLVED",closed);var boundary=closed.plusSeconds(7*86400);
        assertDoesNotThrow(()->request.requireReopen(boundary,"Still unresolved"));
        assertEquals("SUPPORT_REOPEN_WINDOW_CLOSED",assertThrows(SupportRequest.SupportException.class,()->request.requireReopen(boundary.plusNanos(1),"Reason")).code());
        assertThrows(SupportRequest.SupportException.class,()->request.requireReopen(closed.minusNanos(1),"Reason"));
    }
    @Test void reopeningRequiresReasonAndResolvedState(){
        assertEquals("REOPEN_REASON_REQUIRED",assertThrows(SupportRequest.SupportException.class,()->request("RESOLVED",closed).requireReopen(closed,"  ")).code());
        for(String status:java.util.List.of("NEW","PROCESSING","REOPENED"))assertEquals("SUPPORT_NOT_RESOLVED",assertThrows(SupportRequest.SupportException.class,()->request(status,closed).requireReopen(closed,"Reason")).code());
    }
}
