package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.GuestReservationRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GuestReservationService {
    private static final Set<String> STATES=Set.of("PENDING_PAYMENT","CONFIRMED","CHECKED_IN","CHECKED_OUT","CANCELLED","NO_SHOW");
    private final GuestReservationRepository repository;
    public GuestReservationService(GuestReservationRepository repository){this.repository=repository;}
    private long customer(JwtTokenProvider.Session session){
        if(session==null)throw new BookingReadException(401,"AUTHENTICATION_REQUIRED","Vui lòng đăng nhập.");
        return repository.customer(session.accountId(),session.version()==null?0:session.version())
                .orElseThrow(()->new BookingReadException(403,"CUSTOMER_PROFILE_REQUIRED","Phiên hoặc hồ sơ khách hàng không còn hợp lệ."));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ReservationView.Page history(JwtTokenProvider.Session session,String status,LocalDate from,LocalDate to,String keyword,int page){
        if(page<1 || (status!=null && !STATES.contains(status)) || (from!=null && to!=null && from.isAfter(to)))
            throw new IllegalArgumentException("Bộ lọc hoặc số trang không hợp lệ.");
        return repository.history(customer(session),new ReservationView.Filter(status,from,to,keyword,page));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ReservationView.Detail detail(JwtTokenProvider.Session session,String code){
        if(code==null || code.isBlank())throw new IllegalArgumentException("Mã đặt phòng không hợp lệ.");
        var result=repository.detail(customer(session),code);
        // Only advertise routes implemented in this revision. UC10/UC12/UC13 will add their actions.
        var r=result.reservation();
        var actions=new java.util.ArrayList<String>();
        if("PENDING_PAYMENT".equals(r.status()) && r.holdExpiresAt()!=null && r.holdExpiresAt().isAfter(repository.now()))actions.add("PAYMENT");
        if(Set.of("PENDING_PAYMENT","CONFIRMED").contains(r.status())
                && (r.paidAmount().signum()==0 || (!result.rooms().isEmpty()&&result.rooms().stream().allMatch(room->room.cancellationPolicy()!=null))))actions.add("CANCEL");
        if("CONFIRMED".equals(r.status()) || ("PENDING_PAYMENT".equals(r.status()) && r.holdExpiresAt()!=null && r.holdExpiresAt().isAfter(repository.now())))actions.add("CHANGE");
        var allocated=result.refunds().stream().filter(f->Set.of("PENDING","DONE").contains(f.status()))
                .map(ReservationView.Refund::amount).reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add);
        if("CONFIRMED".equals(r.status()) && r.totalAmount().subtract(r.paidAmount()).add(allocated).signum()>0)actions.add("PAYMENT");
        actions.add("SUPPORT");
        return new ReservationView.Detail(result.reservation(),result.guest(),result.specialRequests(),result.rooms(),result.nights(),
                result.payments(),result.refunds(),result.services(),result.assignments(),actions);
    }
}
