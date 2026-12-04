package com.Hotel.Module_DanhGia.service;

import com.Hotel.Module_DanhGia.config.ReviewPolicySettings;
import com.Hotel.Module_DanhGia.entity.Review;
import com.Hotel.Module_DanhGia.entity.ReviewDraft;
import com.Hotel.Module_DanhGia.entity.ReviewEligibility;
import com.Hotel.Module_DanhGia.entity.ReviewException;
import com.Hotel.Module_DanhGia.repository.ReviewRepository;
import com.Hotel.Module_DatPhong.repository.CancellationRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ReviewService {
    private final ReviewRepository repository;
    private final CancellationRepository customers;
    private final ReviewPolicySettings settings;
    public ReviewService(ReviewRepository repository,CancellationRepository customers,ReviewPolicySettings settings){
        this.repository=repository;this.customers=customers;this.settings=settings;
    }

    public Review submit(Session session,String code,Write input,String ip){
        long customer=customer(session);
        var reservation=repository.reservation(code,true);
        var before=repository.review(reservation.id(),false).orElse(null);
        new ReviewEligibility(reservation.customerId(),reservation.status(),reservation.checkOutDate(),before==null?null:before.createdAt())
            .requireCreate(customer,reservation.branchToday());
        if(input==null)throw new ReviewException(400,"INVALID_REVIEW","Review data is required.");
        var draft=input.draft();draft.validate(settings.policy());
        long roomType=selectRoomType(reservation.id(),input.roomTypeId(),null);
        return repository.create(reservation,roomType,draft,customers.customerActor(customer),ip);
    }

    public Review edit(Session session,String code,Write input,String ip){
        long customer=customer(session);
        var reservation=repository.reservation(code,true);
        var before=repository.review(reservation.id(),true).orElse(null);
        new ReviewEligibility(reservation.customerId(),reservation.status(),reservation.checkOutDate(),before==null?null:before.createdAt())
            .requireEdit(customer,repository.now());
        if(input==null)throw new ReviewException(400,"INVALID_REVIEW","Review data is required.");
        var draft=input.draft();draft.validate(settings.policy());
        long roomType=selectRoomType(reservation.id(),input.roomTypeId(),before.roomTypeId());
        return repository.update(reservation,before,roomType,draft,customers.customerActor(customer),ip);
    }

    // Identity verification acquires shared row locks to fence account/role changes.
    @Transactional
    public Review mine(Session session,String code){
        long customer=customer(session);
        var reservation=repository.reservation(code,false);
        if(customer!=reservation.customerId())throw new ReviewException(403,"REVIEW_FORBIDDEN","Only the reservation customer may read this review.");
        return repository.review(reservation.id(),false).orElseThrow(()->new ReviewException(404,"REVIEW_NOT_FOUND","Review not found."));
    }

    private long customer(Session session){
        if(session==null)throw new ReviewException(401,"AUTHENTICATION_REQUIRED","Please sign in.");
        return customers.lockCustomer(session.accountId(),session.version()==null?0:session.version());
    }
    private long selectRoomType(long reservation,Long requestedType,Long existingType){
        List<Long> purchased=repository.purchasedRoomTypes(reservation);
        if(purchased.isEmpty())throw new ReviewException(409,"REVIEW_ROOM_TYPE_UNAVAILABLE","The reservation has no room type to review.");
        Long selected=requestedType==null?existingType:requestedType;
        if(purchased.size()==1){
            long only=purchased.get(0);
            if(selected!=null&&selected!=only)throw new ReviewException(400,"ROOM_TYPE_NOT_BOOKED","Choose a room type from this reservation.");
            return only;
        }
        if(selected==null)throw new ReviewException(400,"REVIEW_ROOM_TYPE_REQUIRED","Choose one room type from this reservation.");
        if(purchased.stream().noneMatch(id->Objects.equals(id,selected)))
            throw new ReviewException(400,"ROOM_TYPE_NOT_BOOKED","Choose a room type from this reservation.");
        return selected;
    }
    public record Write(Long roomTypeId,Integer score,Integer cleanliness,Integer locationScore,Integer serviceScore,
            Integer amenitiesScore,String content){
        ReviewDraft draft(){return new ReviewDraft(score,cleanliness,locationScore,serviceScore,amenitiesScore,content);}
    }
}
