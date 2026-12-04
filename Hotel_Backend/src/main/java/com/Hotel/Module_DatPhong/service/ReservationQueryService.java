package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.StaffReservationRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(isolation=Isolation.REPEATABLE_READ)
public class ReservationQueryService {
    private static final Set<String> STATES=Set.of("PENDING_PAYMENT","CONFIRMED","CHECKED_IN","CHECKED_OUT","CANCELLED","NO_SHOW");
    private final StaffReservationRepository repository;
    private final ManagementIdentityRepository identities;
    private final com.Hotel.Module_CheckInCheckOut.service.BillingService billing;
    private final com.Hotel.Module_CheckInCheckOut.repository.StayRepository stays;
    private final com.Hotel.Module_CheckInCheckOut.service.CheckInService checkin;
    public ReservationQueryService(StaffReservationRepository repository,ManagementIdentityRepository identities,
        com.Hotel.Module_CheckInCheckOut.service.BillingService billing,com.Hotel.Module_CheckInCheckOut.repository.StayRepository stays,
        com.Hotel.Module_CheckInCheckOut.service.CheckInService checkin){this.repository=repository;this.identities=identities;this.billing=billing;this.stays=stays;this.checkin=checkin;}
    private Long scope(String email,Session session,Long requested){
        var actor=identities.requireReservationOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
        if(requested!=null&&requested<=0)throw new IllegalArgumentException("Invalid branch filter.");
        if("ADMIN".equals(actor.role()))return requested;
        if(requested!=null&&!requested.equals(actor.branchId()))throw new BookingReadException(403,"BRANCH_FORBIDDEN","The reservation is outside your branch.");
        return actor.branchId();
    }
    private static String clean(String value){return value==null||value.isBlank()?null:value.strip();}
    private static boolean reversed(LocalDate from,LocalDate to){return from!=null&&to!=null&&from.isAfter(to);}
    public StaffReservationView.Page search(String email,Session session,StaffReservationView.Filter input){
        Long branch=scope(email,session,input.branchId());String state=clean(input.status());
        if(input.page()<1||(state!=null&&!STATES.contains(state))||reversed(input.checkInFrom(),input.checkInTo())||reversed(input.checkOutFrom(),input.checkOutTo()))
            throw new IllegalArgumentException("Invalid reservation filters or page.");
        return repository.search(branch,new StaffReservationView.Filter(branch,clean(input.code()),clean(input.name()),clean(input.phone()),clean(input.email()),state,
            input.checkInFrom(),input.checkInTo(),input.checkOutFrom(),input.checkOutTo(),input.page()));
    }
    public StaffReservationView.Detail detail(String email,Session session,String code){
        Long branch=scope(email,session,null);
        if(code==null||code.isBlank())throw new IllegalArgumentException("Reservation code is required.");
        var result=repository.detail(branch,code.strip());var d=result.detail();
        var actions=new java.util.ArrayList<String>();
        if(!result.readOnly())actions.add("EDIT_NOTES");
        if(Set.of("PENDING_PAYMENT","CONFIRMED").contains(d.reservation().status())
                &&(d.reservation().paidAmount().signum()==0||(!d.rooms().isEmpty()&&d.rooms().stream().allMatch(r->r.cancellationPolicy()!=null))))actions.add("CANCEL");
        if(("CONFIRMED".equals(d.reservation().status())
                ||("PENDING_PAYMENT".equals(d.reservation().status())&&d.reservation().holdExpiresAt()!=null
                    &&d.reservation().holdExpiresAt().isAfter(repository.now())))&&d.assignments().isEmpty())actions.add("CHANGE");
        var collection=collection(d);
        if(collection!=null)actions.add("RECORD_PAYMENT");
        var operator=identities.requireReservationOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
        if(("ADMIN".equals(operator.role())||"RECEPTIONIST".equals(operator.role()))&&"CONFIRMED".equals(d.reservation().status())){
            if(checkin.canStart(d.reservation().reservationId(),new com.Hotel.Module_CheckInCheckOut.entity.Receptionist(operator.id(),operator.branchId(),operator.role())))actions.add("CHECK_IN");
        }
        return new StaffReservationView.Detail(new ReservationView.Detail(d.reservation(),d.guest(),d.specialRequests(),d.rooms(),d.nights(),d.payments(),d.refunds(),d.services(),d.assignments(),actions),
            result.customer(),result.version(),result.readOnly(),collection);
    }
    private StaffReservationView.CollectionOptions collection(ReservationView.Detail detail){
        var r=detail.reservation();if(StaffReservationView.readOnly(r.status()))return null;
        var allocated=detail.refunds().stream().filter(f->Set.of("PENDING","DONE").contains(f.status())).map(ReservationView.Refund::amount)
            .reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add);
        var maximum=r.totalAmount().subtract(r.paidAmount()).add(allocated);
        var minimum=new java.math.BigDecimal("0.01");
        if("PENDING_PAYMENT".equals(r.status())){
            if(r.holdExpiresAt()==null||!r.holdExpiresAt().isAfter(repository.now()))return null;
            minimum=com.Hotel.Module_Payment.entity.PaymentPlan.DEPOSIT.amount(r.totalAmount()).subtract(r.paidAmount()).add(allocated).max(minimum);
        }else if("CHECKED_IN".equals(r.status())){
            try{maximum=billing.calculate(stays.reservation(r.reservationId(),false)).remainingAmount();}
            catch(com.Hotel.Module_CheckInCheckOut.entity.StayException invalidBill){return null;}
        }else if(!"CONFIRMED".equals(r.status()))return null;
        return maximum.compareTo(minimum)>=0?new StaffReservationView.CollectionOptions(minimum,maximum):null;
    }
}
