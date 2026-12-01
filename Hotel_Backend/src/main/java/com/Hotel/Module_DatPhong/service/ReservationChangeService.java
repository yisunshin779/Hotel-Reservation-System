package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.*;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ReservationChangeService {
    private final ReservationChangeRepository changes;
    private final CancellationRepository operations;
    private final GuestReservationRepository guests;
    private final StayLengthPolicy length;
    private final ReservationRefundService refunds;
    private final ObjectMapper json;
    private final com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities;
    public ReservationChangeService(ReservationChangeRepository changes,CancellationRepository operations,GuestReservationRepository guests,
            StayLengthPolicy length,ReservationRefundService refunds,ObjectMapper json,
            com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository identities) {
        this.changes=changes;this.operations=operations;this.guests=guests;this.length=length;this.refunds=refunds;this.json=json;this.identities=identities;
    }
    private ReservationChange.Target normalize(ReservationChange.Target target) {
        if(target==null || target.checkIn()==null || target.checkOut()==null || !target.checkIn().isBefore(target.checkOut())
                || target.guestCount()<=0 || target.items()==null || target.items().isEmpty()
                || target.items().stream().anyMatch(item->item==null || item.roomTypeId()<=0 || item.roomTypeId()>Integer.MAX_VALUE || item.quantity()<=0))
            throw new IllegalArgumentException("Ngày, số người và danh sách loại phòng mới không hợp lệ.");
        var items=target.items().stream().sorted(Comparator.comparingLong(ReservationChange.Item::roomTypeId)).toList();
        if(items.stream().map(ReservationChange.Item::roomTypeId).distinct().count()!=items.size())
            throw new IllegalArgumentException("Không được lặp loại phòng trong cùng yêu cầu.");
        return new ReservationChange.Target(target.checkIn(),target.checkOut(),target.guestCount(),items);
    }
    private void session(JwtTokenProvider.Session session){if(session==null)throw new BookingReadException(401,"AUTHENTICATION_REQUIRED","Vui lòng đăng nhập.");}
    private void eligible(ReservationChangeRepository.Context context,ReservationChange.Target target) {
        if(!Set.of("PENDING_PAYMENT","CONFIRMED").contains(context.status()))
            throw new BookingReadException(409,"RESERVATION_NOT_CHANGEABLE","Trạng thái đơn không cho phép thay đổi.");
        if("PENDING_PAYMENT".equals(context.status()) && (context.holdExpiresAt()==null || !context.holdExpiresAt().isAfter(operations.now())))
            throw new BookingReadException(409,"HOLD_EXPIRED","Giữ chỗ đã hết hạn, vui lòng tìm và đặt lại phòng.");
        if(target.checkIn().isBefore(context.localToday()))throw new IllegalArgumentException("Ngày nhận mới không được ở quá khứ của chi nhánh.");
        length.require(target.checkIn(),target.checkOut());
    }
    private String hash(Object value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(value).getBytes(StandardCharsets.UTF_8)));}
        catch(JsonProcessingException ex){throw new java.io.UncheckedIOException(ex);}
        catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }
    private ReservationChange.Quote quote(ReservationChangeRepository.Context context,ReservationChange.Target target) {
        var rooms=changes.quoteRooms(context,target);
        var subtotal=rooms.stream().map(ReservationChange.Room::subtotal).reduce(BigDecimal.ZERO,BigDecimal::add);
        var balance=ReservationChange.balance(subtotal,context.originalDiscount(),context.paid(),context.allocatedRefunds());
        var bare=new ReservationChange.Quote(context.code(),context.version(),target,rooms,subtotal,balance.discount(),balance.total(),
                balance.total().subtract(context.total()),balance.balanceDue(),balance.refundNew(),null);
        String token=hash(List.of(bare,context.paid(),context.allocatedRefunds()));
        return new ReservationChange.Quote(bare.code(),bare.version(),target,rooms,subtotal,bare.discount(),bare.total(),bare.priceDifference(),
                bare.balanceDue(),bare.refundNew(),token);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ReservationChange.Quote preview(JwtTokenProvider.Session session,String code,ReservationChange.Target input) {
        session(session);var target=normalize(input);
        long customer=guests.customer(session.accountId(),session.version()==null?0:session.version())
                .orElseThrow(()->new BookingReadException(403,"CUSTOMER_PROFILE_REQUIRED","Phiên hoặc hồ sơ khách không còn hợp lệ."));
        var context=changes.owned(customer,code,false);eligible(context,target);
        return quote(context,target);
    }
    @Transactional
    public ReservationChange.Result confirm(JwtTokenProvider.Session session,String code,UUID key,ReservationChange.Target input,Long version,String quoteToken) {
        session(session);var target=normalize(input);
        if(key==null || version==null || version<0 || quoteToken==null || !quoteToken.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Cần khóa yêu cầu, phiên bản đơn và mã báo giá đã xem.");
        long customer=operations.lockCustomer(session.accountId(),session.version()==null?0:session.version());
        var context=changes.owned(customer,code,true);
        String requestHash=hash(List.of(target,version,quoteToken));
        var replay=changes.replay(context.id(),key);
        if(replay.isPresent()) {
            if(!replay.get().requestHash().equals(requestHash))throw new BookingReadException(409,"CHANGE_REQUEST_CONFLICT","Khóa đã dùng cho yêu cầu thay đổi khác.");
            return replay.get().result();
        }
        eligible(context,target);
        if(context.version()!=version)throw changed();
        changes.lockTypes(context.id(),target.items());
        // Recheck after waiting for inventory locks, including the wall-clock deadline of an unpaid hold.
        context=changes.owned(customer,code,false);
        eligible(context,target);
        var quote=quote(context,target);
        if(!quote.quoteToken().equals(quoteToken))throw changed();
        String status="PENDING_PAYMENT".equals(context.status()) && quote.total().signum()==0?"CONFIRMED":context.status();
        long actor=operations.customerActor(customer);
        return complete(context,quote,key,requestHash,actor,status,"CUSTOMER_RESERVATION_CHANGED",
                com.Hotel.Module_NhatKy.repository.AuditRequestMetadata.remoteAddress());
    }
    private ReservationChange.Result complete(ReservationChangeRepository.Context context,ReservationChange.Quote quote,
            UUID key,String requestHash,long actor,String status,String auditAction,String ip) {
        var allocations=refunds.plan(context.id(),quote.refundNew());
        var base=changes.apply(context,quote,key,requestHash,actor,status,auditAction,ip);
        var refundRows=refunds.initiate(context.id(),"CHANGE:"+context.id()+":"+key,"Hoàn chênh lệch đổi đơn",allocations,actor);
        changes.linkRefunds(base.changeId(),refundRows);
        var result=new ReservationChange.Result(base.changeId(),base.code(),base.version(),base.status(),base.holdExpiresAt(),base.quote(),refundRows);
        operations.notice(context.id(),"CHANGE:"+result.changeId(),"Đã thay đổi đặt phòng "+quote.code(),
                "Đơn "+quote.code()+" đã được thay đổi.\nNhận phòng: "+quote.target().checkIn()+"\nTrả phòng: "+quote.target().checkOut()
                        +"\nTiền phòng: "+quote.subtotal()+"\nGiảm giá giữ theo mức đã chốt: "+quote.discount()+"\nTổng mới: "+quote.total()
                        +"\nSố còn phải thanh toán (đã trừ các khoản dành hoàn): "+quote.balanceDue()+"\nHoàn chênh lệch mới: "+quote.refundNew()
                        +"\nCác khoản CASH hoàn chênh lệch chờ lễ tân thực trả; phương thức MOCK chỉ hoàn giả lập.");
        return result;
    }
    private com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository.Operator staff(String email,JwtTokenProvider.Session session){
        return identities.requireReservationOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
    }
    private Long branch(com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository.Operator actor){
        return "ADMIN".equals(actor.role())?null:actor.branchId();
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ReservationChange.Quote previewByStaff(String email,JwtTokenProvider.Session session,String code,ReservationChange.Target input){
        var actor=staff(email,session);var target=normalize(input);
        var context=changes.scoped(branch(actor),code,false);eligible(context,target);
        return quote(context,target);
    }
    @Transactional
    public ReservationChange.Result confirmByStaff(String email,JwtTokenProvider.Session session,String code,UUID key,
            ReservationChange.Target input,Long version,String quoteToken,String ip){
        var actor=staff(email,session);
        var target=normalize(input);
        if(key==null||version==null||version<0||quoteToken==null||!quoteToken.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Cần khóa yêu cầu, phiên bản đơn và mã báo giá đã xem.");
        Long branch=branch(actor);
        var context=changes.scoped(branch,code,true);
        String requestHash=hash(List.of(target,version,quoteToken));
        var replay=changes.replay(context.id(),key);
        if(replay.isPresent()){
            if(!replay.get().requestHash().equals(requestHash))throw new BookingReadException(409,"CHANGE_REQUEST_CONFLICT","Khóa đã dùng cho yêu cầu thay đổi khác.");
            return replay.get().result();
        }
        eligible(context,target);
        if(context.version()!=version)throw changed();
        changes.lockTypes(context.id(),target.items());
        context=changes.scoped(branch,code,false);
        eligible(context,target);
        var quote=quote(context,target);
        if(!quote.quoteToken().equals(quoteToken))throw changed();
        String status="PENDING_PAYMENT".equals(context.status())&&quote.total().signum()==0?"CONFIRMED":context.status();
        return complete(context,quote,key,requestHash,actor.id(),status,"STAFF_RESERVATION_CHANGED",ip);
    }
    private BookingReadException changed(){return new BookingReadException(409,"CHANGE_QUOTE_CHANGED","Đơn hoặc báo giá đã thay đổi; vui lòng xem lại trước khi xác nhận.");}
}
