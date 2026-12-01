package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.BookingReadException;
import com.Hotel.Module_DatPhong.entity.ReservationCancellation;
import com.Hotel.Module_DatPhong.entity.RefundAllocation;
import com.Hotel.Module_DatPhong.repository.CancellationRepository;
import com.Hotel.Module_CheckInCheckOut.entity.*;
import com.Hotel.Module_CheckInCheckOut.repository.StayRepository;
import java.time.Clock;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import com.Hotel.config.MockPaymentPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cash execution of the immutable obligation produced by UC10. Shares the stay reservation lock. */
@Service
public class ReservationRefundService {
    private final CancellationRepository cancellations;
    private final StayRepository stays;
    private final Clock clock;
    private final com.Hotel.Module_DatPhong.repository.ReservationChangeRepository changes;
    private final MockPaymentPolicy mock;
    private final com.Hotel.Module_DatPhong.repository.NoShowRepository noShows;
    public ReservationRefundService(CancellationRepository cancellations,StayRepository stays,Clock clock,
            com.Hotel.Module_DatPhong.repository.ReservationChangeRepository changes,MockPaymentPolicy mock,
            com.Hotel.Module_DatPhong.repository.NoShowRepository noShows) {
        this.cancellations=cancellations;this.stays=stays;this.clock=clock;this.changes=changes;this.mock=mock;this.noShows=noShows;
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public List<RefundAllocation> plan(long reservation,BigDecimal amount) {
        stays.reservation(reservation,true);
        if(amount==null || amount.signum()<0)throw new IllegalArgumentException("Số tiền hoàn không hợp lệ.");
        var allocations=new ArrayList<RefundAllocation>();var remaining=amount;
        for(var payment:cancellations.refundablePayments(reservation)) {
            if(remaining.signum()==0)break;
            var portion=remaining.min(payment.available());if(portion.signum()<=0)continue;
            if(!mock.allows(payment.method()))throw new BookingReadException(409,MockPaymentPolicy.DISABLED_CODE,MockPaymentPolicy.DISABLED_MESSAGE);
            allocations.add(new RefundAllocation(payment.id(),payment.method(),portion));remaining=remaining.subtract(portion);
        }
        if(remaining.signum()!=0)throw new BookingReadException(409,"REFUND_CAPACITY_CONFLICT","Khoản thu không đủ hạn mức hoàn; cần đối soát.");
        return List.copyOf(allocations);
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public List<ReservationCancellation.Refund> initiate(long reservation,String sourceKey,String reason,List<RefundAllocation> plan,Long actor) {
        stays.reservation(reservation,true);
        var result=new ArrayList<ReservationCancellation.Refund>();
        for(var allocation:plan) {
            var refund=stays.createRefund(reservation,allocation.paymentId(),allocation.amount(),sourceKey+":"+allocation.paymentId(),reason,
                    !"CASH".equals(allocation.method()),actor,clock.instant());
            if(actor!=null)stays.audit(actor,reservation,"BOOKING_REFUND_REQUEST","{\"refundId\":"+refund.id()+",\"paymentId\":"+refund.paymentId()
                    +",\"amount\":"+refund.amount()+",\"status\":\""+refund.status()+"\"}");
            result.add(new ReservationCancellation.Refund(refund.id(),refund.paymentId(),refund.method(),refund.amount(),refund.status()));
        }
        return List.copyOf(result);
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ReservationCancellation.CashPage queue(int page,Receptionist actor) {
        actor.authorize(actor.branchId());
        if(page<1)throw new IllegalArgumentException("Số trang phải từ 1.");
        return cancellations.pendingCash(actor.branchId(),page);
    }
    @Transactional(readOnly=true)
    public ReservationCancellation pending(long id,Receptionist actor) {
        var reservation=stays.reservation(id,false);actor.authorize(reservation.branchId());
        return cancellations.cancellation(id).orElseThrow(()->new BookingReadException(404,"CANCELLATION_NOT_FOUND","Đơn chưa có kết quả hủy theo UC10."));
    }
    @Transactional
    public Refund confirmCash(long id,long refundId,boolean cashReturned,Receptionist actor) {
        var reservation=stays.reservation(id,true);actor.authorize(reservation.branchId());
        var cancellation=cancellations.cancellation(id);
        var changed=changes.changeRefundCode(id,refundId);
        var noShow=noShows.outcome(id);
        boolean noShowRefund=noShows.ownsRefund(id,refundId);
        if(cancellation.isEmpty() && changed.isEmpty() && !noShowRefund)throw new BookingReadException(404,"REFUND_OBLIGATION_NOT_FOUND","Khoản hoàn chưa có nguồn nghiệp vụ hợp lệ.");
        var refund=stays.refund(id,refundId);
        if(!"CASH".equals(refund.method()))throw StayException.conflict("NOT_CASH_REFUND","Chỉ xác nhận khoản hoàn tiền mặt.");
        if(!cashReturned)throw StayException.conflict("CASH_REFUND_NOT_CONFIRMED","Cần xác nhận đã trả tiền mặt thực tế cho khách.");
        if("DONE".equals(refund.status()))return refund;
        if((cancellation.isPresent() && reservation.status()!=ReservationStatus.CANCELLED)
                || reservation.status()==ReservationStatus.CHECKED_OUT || !"PENDING".equals(refund.status()))
            throw StayException.conflict("INVALID_REFUND_STATE","Khoản hoàn phải đang chờ và hóa đơn chưa đóng.");
        var payment=stays.payment(refund.paymentId());
        if(!"PAID".equals(payment.status()) || payment.reservationId()!=id
                || stays.allocatedRefunds(id,payment.id(),null).compareTo(payment.amount())>0
                || (cancellation.isPresent() && stays.allocatedRefunds(id,null,null).compareTo(cancellation.get().refundTotal())>0)
                || (reservation.status()==ReservationStatus.NO_SHOW && noShow.isPresent() && stays.allocatedRefunds(id,null,null).compareTo(noShow.get().refundTotal())>0))
            throw StayException.conflict("REFUND_CAPACITY_CONFLICT","Khoản hoàn không khớp tiền thực thu hoặc kết quả hủy; cần đối soát.");
        stays.completeRefund(refundId,actor.id(),clock.instant());
        var completed=stays.refund(id,refundId);
        stays.audit(actor.id(),id,cancellation.isPresent()?"CANCELLATION_CASH_REFUND":noShowRefund?"NO_SHOW_CASH_REFUND":"CHANGE_CASH_REFUND",
                "{\"refundId\":"+completed.id()+",\"paymentId\":"+completed.paymentId()+",\"amount\":"+completed.amount()
                    +",\"method\":\""+completed.method()+"\",\"status\":\""+completed.status()+"\"}");
        cancellations.notice(id,"CASH_REFUND:"+refundId,"Đã hoàn tiền mặt cho đơn "+reservation.code(),
                "Lễ tân đã xác nhận trả tiền mặt cho đơn "+reservation.code()+".\nKhoản hoàn #"+refundId+": "+refund.amount()
                        +(cancellation.isPresent()?"\nTiền giữ lại theo kết quả hủy: "+cancellation.get().retained():noShowRefund?
                                "\nHoàn chênh lệch no-show; tiền giữ lại: "+noShow.orElseThrow().retained():"\nHoàn chênh lệch do thay đổi đặt phòng."));
        return completed;
    }
}
