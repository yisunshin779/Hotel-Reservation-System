package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.BookingReadException;
import com.Hotel.Module_DatPhong.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NoShowService {
    private final NoShowRepository repository;
    private final ReservationRefundService refunds;
    private final CancellationRepository notices;
    private final com.Hotel.Module_DatPhong.entity.NoShowPolicy policy;
    public NoShowService(NoShowRepository repository,ReservationRefundService refunds,CancellationRepository notices,com.Hotel.Module_DatPhong.entity.NoShowPolicy policy){
        this.repository=repository;this.refunds=refunds;this.notices=notices;this.policy=policy;
    }
    @Transactional
    public boolean process(long id){
        var optional=repository.lockDue(id);if(optional.isEmpty())return false;
        var candidate=optional.get();
        var fee=policy.calculateFee(candidate.firstNight());
        var retained=fee.min(candidate.paid());
        var refundTotal=candidate.paid().subtract(retained);
        if(candidate.allocatedRefunds().compareTo(refundTotal)>0)
            throw new BookingReadException(409,"NO_SHOW_REFUND_CONFLICT","Khoản đã hoàn/dành hoàn vượt số được hoàn no-show; cần đối soát.");
        var plan=refunds.plan(id,refundTotal.subtract(candidate.allocatedRefunds()));
        repository.mark(candidate,fee,retained,refundTotal);
        var result=refunds.initiate(id,"NO_SHOW:"+id,"Hoàn chênh lệch no-show",plan,null);
        repository.link(id,result);
        notices.notice(id,"NO_SHOW:"+id,"Đặt phòng không đến "+candidate.code(),
                "Đơn "+candidate.code()+" đã quá giờ chốt và được ghi nhận không đến.\nPhí no-show (mặc định đêm đầu): "+fee
                        +"\nTiền đã giữ lại từ khoản thực thu: "+retained+"\nTổng được hoàn: "+refundTotal
                        +"\nNếu chưa có khoản thực thu, phí chỉ được ghi nhận; hệ thống không tự thu tiền. Hoàn CASH chờ lễ tân thực trả; MOCK chỉ là mô phỏng.");
        return true;
    }
}
