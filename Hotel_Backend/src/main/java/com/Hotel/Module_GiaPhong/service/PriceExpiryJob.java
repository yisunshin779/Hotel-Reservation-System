package com.Hotel.Module_GiaPhong.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** UC24 state machine: past rules become expired without changing booked nightly snapshots. */
@Component
@ConditionalOnExpression("'${hotel.schema.mode:operational}' == 'operational' and ${hotel.booking.canonical-enabled:false} and ${hotel.pricing.expiry-enabled:true}")
public class PriceExpiryJob {
    private final PriceManagementService service;
    public PriceExpiryJob(PriceManagementService service){this.service=service;}
    @Scheduled(fixedDelayString="${hotel.pricing.expiry-scan-ms:60000}")
    public void scan(){service.expireDue();}
}
