package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.BookingReadException;
import com.Hotel.Module_DatPhong.repository.*;
import com.Hotel.Module_CheckInCheckOut.entity.Receptionist;
import java.util.*;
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
        var fee=policy.calculateFee(candidate.lines());
        // Money still held = PAID payments minus refunds already recorded (DONE, or PENDING CASH reserved), e.g. by a
        // UC09 change that shortened the stay. Only that can be retained; the fee itself is recorded in full.
        // refund_total stays cumulative (earlier refunds + the no-show difference) because guard_no_show_refund_total
        // (V24) and confirmCash compare every PENDING/DONE refund of the reservation against it.
        var held=candidate.paid().subtract(candidate.allocatedRefunds());
        if(held.signum()<0)
            throw new BookingReadException(409,"NO_SHOW_REFUND_CONFLICT","Tổng đã hoàn/dành hoàn vượt tổng đã thu; cần đối soát.");
        var retained=fee.min(held);
        var refundTotal=candidate.paid().subtract(retained);
        var plan=refunds.plan(id,held.subtract(retained));
        repository.mark(candidate,fee,retained,refundTotal,feeBasis(candidate.lines()));
        var result=refunds.initiate(id,"NO_SHOW:"+id,"Hoàn chênh lệch no-show",plan,null);
        repository.link(id,result);
        notices.notice(id,"NO_SHOW:"+id,"Đặt phòng không đến "+candidate.code(),
                "Đơn "+candidate.code()+" đã quá giờ chốt và được ghi nhận không đến.\nPhí no-show theo chính sách loại phòng: "+fee
                        +" ("+describe(candidate.lines())+")"
                        +"\nTiền đã giữ lại từ khoản thực thu: "+retained+"\nTổng được hoàn: "+refundTotal
                        +(candidate.allocatedRefunds().signum()>0?" (gồm "+candidate.allocatedRefunds()+" đã hoàn/đang chờ hoàn trước đó; hoàn thêm "
                                +held.subtract(retained)+")":"")
                        +"\nNếu chưa có khoản thực thu, phí chỉ được ghi nhận; hệ thống không tự thu tiền. Hoàn CASH chờ lễ tân thực trả; MOCK chỉ là mô phỏng.");
        return true;
    }
    /** Audit trail of the rule applied to each line; ruleNights null means the default first night. */
    static String feeBasis(List<com.Hotel.Module_DatPhong.entity.NoShowPolicy.BookedLine> lines){
        var out=new StringBuilder("[");
        for(var line:lines){
            if(out.length()>1)out.append(',');
            out.append("{\"roomTypeId\":").append(line.roomTypeId())
               .append(",\"ruleNights\":").append(line.feeNights()==null?"null":line.feeNights().toString())
               .append(",\"chargedNights\":").append(com.Hotel.Module_DatPhong.entity.RoomTypeNoShowPolicy.chargedNights(line))
               .append(",\"defaultFirstNight\":").append(line.feeNights()==null).append('}');
        }
        return out.append(']').toString();
    }
    private static String describe(List<com.Hotel.Module_DatPhong.entity.NoShowPolicy.BookedLine> lines){
        var parts=new ArrayList<String>();
        for(var line:lines)parts.add(line.feeNights()==null?"mặc định đêm đầu":
                com.Hotel.Module_DatPhong.entity.RoomTypeNoShowPolicy.chargedNights(line)+" đêm đầu theo loại phòng");
        return String.join("; ",parts);
    }
    @Transactional
    public com.Hotel.Module_DatPhong.entity.NoShowRestoration restore(String code,String reason,Receptionist actor){
        if(code==null||code.isBlank())throw new IllegalArgumentException("Mã đơn là bắt buộc.");
        String why=reason==null?null:reason.strip();
        if(why==null||why.isBlank())throw new IllegalArgumentException("Lý do khôi phục là bắt buộc.");
        var candidate=repository.lockForRestore(code,actor.branchId());
        actor.authorize(candidate.branchId());
        if(!"NO_SHOW".equals(candidate.status()))throw new BookingReadException(409,"INVALID_RESERVATION_STATE","Chỉ khôi phục được đơn đang ở trạng thái no-show.");
        if(!candidate.hasOutcome())throw new BookingReadException(409,"NO_SHOW_OUTCOME_MISSING","Thiếu kết quả no-show; cần đối soát trước khi khôi phục.");
        var types=repository.roomTypes(candidate.id());
        if(types.isEmpty())throw new BookingReadException(409,"NO_SHOW_INVENTORY_MISSING","Đơn không có dòng phòng để khôi phục.");
        repository.lockTypes(types);
        var today=repository.today(candidate.branchId());
        if(!candidate.checkout().isAfter(today))throw new BookingReadException(409,"NO_SHOW_STAY_ENDED","Kỳ ở đã kết thúc; không thể khôi phục tồn.");
        for(long type:types)if(!repository.roomTypeActive(type))
            throw new BookingReadException(409,"ROOM_TYPE_INACTIVE","Loại phòng đã ngừng hoạt động; không thể khôi phục đơn.");
        var nights=repository.remainingNights(candidate.id(),today);
        if(nights.isEmpty())throw new BookingReadException(409,"NO_SHOW_INVENTORY_MISSING","Không còn đêm lưu trú hiệu lực để khôi phục.");
        for(var night:nights)if(repository.available(night.roomTypeId(),night.date())<night.quantity())
            throw new BookingReadException(409,"NO_SHOW_INVENTORY_UNAVAILABLE","Không còn đủ phòng cho toàn bộ các đêm còn hiệu lực; hãy tạo đơn walk-in theo UC14.");
        return repository.restore(candidate,actor.id(),why);
    }
}
