package com.Hotel.Module_CheckInCheckOut.service;

import com.Hotel.Module_CheckInCheckOut.entity.*;
import com.Hotel.Module_CheckInCheckOut.repository.ServiceUsageRepository;
import com.Hotel.Module_CheckInCheckOut.repository.StayRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ServiceUsageService {
    private final StayRepository stays;
    private final ServiceUsageRepository usages;
    private final Clock clock;
    public ServiceUsageService(StayRepository stays, ServiceUsageRepository usages, Clock clock) {
        this.stays=stays; this.usages=usages; this.clock=clock;
    }
    private Reservation reservation(long id,Receptionist actor,boolean lock) {
        var reservation=stays.reservation(id,lock);
        actor.authorize(reservation.branchId());
        if(lock && reservation.status()!=ReservationStatus.CHECKED_IN)
            throw StayException.conflict("INVALID_RESERVATION_STATE","Chỉ ghi hoặc điều chỉnh dịch vụ trong thời gian lưu trú.");
        return reservation;
    }
    @Transactional(readOnly=true)
    public List<ServiceUsageRepository.Offering> catalogue(long id,Receptionist actor) {
        return usages.catalogue(reservation(id,actor,false).branchId());
    }
    @Transactional(readOnly=true)
    public List<ServiceUsage> list(long id,Receptionist actor) {
        reservation(id,actor,false); return usages.list(id);
    }
    @Transactional
    public ServiceUsage add(long id,long service,int quantity,Instant usedAt,String note,Receptionist actor) {
        var reservation=reservation(id,actor,true);
        Instant time=validate(quantity,usedAt);
        var offering=usages.lockOffering(reservation.branchId(),service);
        long usage=usages.add(id,service,quantity,offering.price(),time,note,actor.id());
        var result=usages.usage(id,usage);
        usages.audit(actor.id(),usage,"SERVICE_USAGE_ADDED",null,null,result); return result;
    }
    @Transactional
    public ServiceUsage edit(long id,long usage,int quantity,Instant usedAt,String note,String reason,Receptionist actor) {
        var reservation=reservation(id,actor,true); requireReason(reason);
        var before=usages.usage(id,usage); requireLive(before);
        usages.edit(usage,quantity,validate(quantity,usedAt==null?before.usedAt():usedAt),note);
        var result=usages.usage(id,usage);
        usages.audit(actor.id(),usage,"SERVICE_USAGE_CHANGED",reason,before,result); return result;
    }
    @Transactional
    public ServiceUsage remove(long id,long usage,String reason,Receptionist actor) {
        reservation(id,actor,true); requireReason(reason);
        var before=usages.usage(id,usage); requireLive(before);
        usages.voidUsage(usage,reason,clock.instant()); var result=usages.usage(id,usage);
        usages.audit(actor.id(),usage,"SERVICE_USAGE_VOIDED",reason,before,result); return result;
    }
    private Instant validate(int quantity,Instant time) {
        if(quantity<1) throw new StayException(400,"INVALID_QUANTITY","Số lượng phải là số nguyên dương.");
        // The report allows selecting the usage time; do not add an undocumented date restriction.
        return time==null?clock.instant():time;
    }
    private void requireReason(String reason) {
        if(reason==null||reason.isBlank()) throw new StayException(400,"REASON_REQUIRED","Phải nhập lý do điều chỉnh dịch vụ.");
    }
    private void requireLive(ServiceUsage usage) {
        if(usage.voidedAt()!=null) throw StayException.conflict("SERVICE_USAGE_VOIDED","Khoản dịch vụ đã bị hủy.");
    }
}
