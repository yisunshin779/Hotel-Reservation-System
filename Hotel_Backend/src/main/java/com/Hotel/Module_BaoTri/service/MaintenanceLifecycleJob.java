package com.Hotel.Module_BaoTri.service;

import com.Hotel.Module_BaoTri.repository.MaintenanceRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${hotel.schema.mode:operational}' == 'operational' and ${hotel.booking.canonical-enabled:false} and ${hotel.maintenance.lifecycle-enabled:true}")
public class MaintenanceLifecycleJob {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(MaintenanceLifecycleJob.class);
    private final MaintenanceRepository repository;
    private final MaintenanceService service;
    public MaintenanceLifecycleJob(MaintenanceRepository repository,MaintenanceService service){this.repository=repository;this.service=service;}
    @Scheduled(fixedDelayString="${hotel.maintenance.scan-ms:60000}")
    public void scan(){for(long id:repository.due()){try{service.process(id);}catch(RuntimeException ex){log.warn("Maintenance {} was not processed ({})",id,ex.getClass().getSimpleName());}}}
}
