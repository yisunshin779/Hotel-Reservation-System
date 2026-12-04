package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.repository.NoShowRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** One transaction per reservation; a failed refund cannot roll back unrelated reservations. */
@Component
@ConditionalOnExpression("'${hotel.schema.mode:operational}' == 'operational' and ${hotel.booking.canonical-enabled:false} and ${hotel.booking.no-show-enabled:false}")
public class NoShowJob {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(NoShowJob.class);
    private final NoShowRepository repository;private final NoShowService service;
    public NoShowJob(NoShowRepository repository,NoShowService service){this.repository=repository;this.service=service;}
    @Scheduled(fixedDelayString="${hotel.booking.no-show-scan-ms:60000}")
    public void scan(){for(long id:repository.due()){try{service.process(id);}catch(RuntimeException ex){log.warn("No-show reservation {} was not processed: {}",id,ex.getMessage());}}}
}
