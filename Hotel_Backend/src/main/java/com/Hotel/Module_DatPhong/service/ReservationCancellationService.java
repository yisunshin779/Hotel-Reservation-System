package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.CancellationRepository;
import com.Hotel.Module_DatPhong.repository.GuestReservationRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReservationCancellationService {
    public record Preview(String code, Instant evaluatedAt, Instant checkinAt, CancellationQuote amounts) {}
    private final CancellationRepository repository;
    private final GuestReservationRepository guests;
    private final ReservationRefundService refunds;
    private final com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities;
    public ReservationCancellationService(CancellationRepository repository, GuestReservationRepository guests,ReservationRefundService refunds,com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities) {
        this.repository=repository;this.guests=guests;this.refunds=refunds;this.identities=identities;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Preview preview(JwtTokenProvider.Session session, String code) {
        if(session==null)throw new BookingReadException(401,"AUTHENTICATION_REQUIRED","Vui lòng đăng nhập.");
        long customer=guests.customer(session.accountId(),session.version()==null?0:session.version())
                .orElseThrow(()->new BookingReadException(403,"CUSTOMER_PROFILE_REQUIRED","Phiên hoặc hồ sơ khách hàng không còn hợp lệ."));
        var context=repository.owned(customer,code);
        if(!Set.of("PENDING_PAYMENT","CONFIRMED").contains(context.status()))
            throw new BookingReadException(409,"RESERVATION_NOT_CANCELLABLE","Trạng thái đơn không cho phép hủy.");
        var now=repository.now();
        var quote=CancellationQuote.calculate(context.total(),context.lines(),context.checkinAt(),now,
                context.paid(),context.refunded(),context.pending());
        return new Preview(context.code(),now,context.checkinAt(),quote);
    }
    @Transactional
    public ReservationCancellation confirm(JwtTokenProvider.Session session,String code,UUID request,String reason,
            BigDecimal expectedFee,BigDecimal expectedRefundTotal) {
        if(session==null)throw new BookingReadException(401,"AUTHENTICATION_REQUIRED","Vui lòng đăng nhập.");
        if(request==null || (reason!=null && reason.length()>500)
                || !validMoney(expectedFee) || !validMoney(expectedRefundTotal))
            throw new IllegalArgumentException("Cần khóa yêu cầu và số tiền đã xem trước hợp lệ; lý do hủy tối đa 500 ký tự.");
        reason=reason==null?"":reason.strip();
        long customer=repository.lockCustomer(session.accountId(),session.version()==null?0:session.version());
        var context=repository.lockOwned(customer,code);
        var replay=repository.cancellation(context.id());
        if(replay.isPresent()) {
            var c=replay.get();
            if(!c.requestId().equals(request) || !c.reason().equals(reason.strip()) || c.fee().compareTo(expectedFee)!=0
                    || c.refundTotal().compareTo(expectedRefundTotal)!=0)
                throw new BookingReadException(409,"CANCELLATION_REQUEST_CONFLICT","Đơn đã được hủy bằng một yêu cầu khác.");
            return c;
        }
        if(!Set.of("PENDING_PAYMENT","CONFIRMED").contains(context.status()))
            throw new BookingReadException(409,"RESERVATION_NOT_CANCELLABLE","Trạng thái đơn không cho phép hủy.");
        var quote=CancellationQuote.calculate(context.total(),context.lines(),context.checkinAt(),repository.now(),
                context.paid(),context.refunded(),context.pending());
        if(quote.fee().compareTo(expectedFee)!=0 || quote.refundTotal().compareTo(expectedRefundTotal)!=0)
            throw new BookingReadException(409,"CANCELLATION_QUOTE_CHANGED","Phí hoặc số tiền hoàn đã thay đổi; vui lòng xem lại báo phí trước khi xác nhận.");
        return complete(context,request,reason,quote,repository.customerActor(customer),null);
    }
    private ReservationCancellation complete(CancellationRepository.Context context,UUID request,String reason,
            CancellationQuote quote,long actor,CancellationRepository.StaffRequest staff){
        String code=context.code();
        // Reserve PENDING and DONE refunds alike; only allocate the remainder, in original payment order.
        // Validate the entire plan before cancellation, inventory release, promo reversal or any refund write.
        var allocations=refunds.plan(context.id(),quote.newRefund());
        if(staff==null)repository.cancel(context,request,reason.strip(),quote,actor);
        else repository.cancelStaff(context,request,reason.strip(),quote,staff);
        refunds.initiate(context.id(),"CANCEL:"+context.id(),reason.isEmpty()?"Hủy đặt phòng":"Hủy đặt phòng: "+reason,allocations,actor);
        var result=repository.cancellation(context.id()).orElseThrow();
        String summary=result.refunds().stream().map(f->"\nKhoản hoàn #"+f.id()+": "+f.amount()+" - "+f.method()+" - "+f.status())
                .reduce("",String::concat);
        repository.notice(context.id(),"CANCEL:"+context.id(),"Đã hủy đặt phòng "+code,
                "Đơn "+code+" đã được hủy.\nLý do: "+reason.strip()+(staff!=null&&staff.waiveFee()?"\nPhí hủy sau miễn: ":"\nPhí theo chính sách: ")+quote.fee()
                        +"\nTiền giữ lại: "+quote.retained()+"\nTổng tiền được hoàn: "+quote.refundTotal()+summary
                        +(staff!=null&&staff.waiveFee()?"\nPhí theo chính sách trước miễn: "+staff.policyFee()+"\nLý do miễn phí: "+staff.waiverReason():"")
                        +"\nKhoản CASH ở trạng thái PENDING chờ lễ tân trả tiền thực tế; DONE với phương thức MOCK là hoàn giả lập.");
        return result;
    }
    public record StaffPreview(Preview cancellation,BigDecimal policyFee,boolean waiveFee,String waiverReason){}
    private com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository.Operator staff(String email,JwtTokenProvider.Session session){
        return identities.requireReservationOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
    }
    private Long branch(com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository.Operator actor){return "ADMIN".equals(actor.role())?null:actor.branchId();}
    private String waiver(boolean waive,String reason){
        String normalized=reason==null?null:reason.strip();
        if(waive&&(normalized==null||normalized.isEmpty()||normalized.length()>500))
            throw new IllegalArgumentException("A fee waiver requires a reason of at most 500 characters.");
        if(!waive&&normalized!=null&&!normalized.isEmpty())throw new IllegalArgumentException("A waiver reason requires an explicit fee waiver.");
        return waive?normalized:null;
    }
    private void cancellable(CancellationRepository.Context context){
        if(!Set.of("PENDING_PAYMENT","CONFIRMED").contains(context.status()))
            throw new BookingReadException(409,"RESERVATION_NOT_CANCELLABLE","The reservation state does not permit cancellation.");
    }
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public StaffPreview previewByStaff(String email,JwtTokenProvider.Session session,String code,boolean waiveFee,String waiverReason){
        var actor=staff(email,session);String waiver=waiver(waiveFee,waiverReason);
        var context=repository.scoped(branch(actor),code,false);cancellable(context);
        Instant now=repository.now();var assessment=CancellationQuote.assess(context.total(),context.lines(),context.checkinAt(),now,
            context.paid(),context.refunded(),context.pending(),waiveFee);
        return new StaffPreview(new Preview(code,now,context.checkinAt(),assessment.quote()),assessment.policyFee(),waiveFee,waiver);
    }
    @Transactional
    public ReservationCancellation confirmByStaff(String email,JwtTokenProvider.Session session,String code,UUID request,String reason,
            boolean waiveFee,String waiverReason,BigDecimal expectedFee,BigDecimal expectedRefundTotal,String ip){
        if(request==null||!validMoney(expectedFee)||!validMoney(expectedRefundTotal)||(reason!=null&&reason.length()>500))
            throw new IllegalArgumentException("A request key, valid previewed amounts and a cancellation reason of at most 500 characters are required.");
        var actor=staff(email,session);String waiver=waiver(waiveFee,waiverReason);reason=reason==null?"":reason.strip();
        var context=repository.scoped(branch(actor),code,true);
        var replay=repository.cancellation(context.id());
        if(replay.isPresent()){
            var c=replay.get();var original=repository.staffRequest(context.id());
            if(original.isEmpty()||original.get().actor()!=actor.id()||original.get().waiveFee()!=waiveFee
                ||!java.util.Objects.equals(original.get().waiverReason(),waiver)||!c.requestId().equals(request)
                ||!c.reason().equals(reason)||c.fee().compareTo(expectedFee)!=0||c.refundTotal().compareTo(expectedRefundTotal)!=0)
                throw new BookingReadException(409,"CANCELLATION_REQUEST_CONFLICT","The reservation was cancelled by a different request.");
            return c;
        }
        cancellable(context);
        var assessment=CancellationQuote.assess(context.total(),context.lines(),context.checkinAt(),repository.now(),
            context.paid(),context.refunded(),context.pending(),waiveFee);var quote=assessment.quote();
        if(quote.fee().compareTo(expectedFee)!=0||quote.refundTotal().compareTo(expectedRefundTotal)!=0)
            throw new BookingReadException(409,"CANCELLATION_QUOTE_CHANGED","Cancellation amounts changed; review the quote again.");
        return complete(context,request,reason,quote,actor.id(),new CancellationRepository.StaffRequest(actor.id(),waiveFee,waiver,assessment.policyFee(),ip));
    }
    private boolean validMoney(BigDecimal value){return value!=null && value.signum()>=0 && value.scale()<=2 && value.precision()<=14;}
}
