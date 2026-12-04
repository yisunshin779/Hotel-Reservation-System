package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.ArrivalDeadlineRepository;
import com.Hotel.Module_CheckInCheckOut.entity.Receptionist;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ArrivalDeadlineService {
    private final ArrivalDeadlineRepository repository;
    public ArrivalDeadlineService(ArrivalDeadlineRepository repository){this.repository=repository;}
    @Transactional(readOnly=true)
    public ArrivalDeadline get(long reservation,Receptionist actor){
        var context=repository.find(reservation,false);actor.authorize(context.branchId());
        return new ArrivalDeadline(reservation,context.deadline(),context.version());
    }
    @Transactional
    public ArrivalDeadline extend(long reservation,Instant deadline,Long expectedVersion,String reason,Receptionist actor){
        if(deadline==null || expectedVersion==null || expectedVersion<0 || (reason!=null && reason.length()>500))
            throw new IllegalArgumentException("Cần thời điểm đến mới và phiên bản đơn hợp lệ.");
        var context=repository.find(reservation,true);actor.authorize(context.branchId());
        if(!"CONFIRMED".equals(context.status()))throw new BookingReadException(409,"INVALID_RESERVATION_STATE","Chỉ gia hạn đơn đã xác nhận, chưa nhận phòng.");
        if(context.deadline().equals(deadline) && context.version()==expectedVersion+1)
            return new ArrivalDeadline(reservation,deadline,context.version());
        if(context.version()!=expectedVersion)throw new BookingReadException(409,"STALE_RESERVATION_VERSION","Đơn đã thay đổi; vui lòng tải lại.");
        if(!deadline.isAfter(context.deadline()) || !deadline.isAfter(repository.now()) || !deadline.isBefore(context.checkout()))
            throw new IllegalArgumentException("Giờ chốt mới phải sau giờ chốt hiện tại, còn ở tương lai và trước giờ trả phòng của đơn.");
        return repository.save(context,deadline,actor.id(),reason==null?"":reason.strip());
    }
}
