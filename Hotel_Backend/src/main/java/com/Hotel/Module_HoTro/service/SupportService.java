package com.Hotel.Module_HoTro.service;

import com.Hotel.Module_HoTro.entity.SupportRequest;
import com.Hotel.Module_HoTro.entity.SupportRequest.SupportException;
import com.Hotel.Module_HoTro.entity.SupportReply;
import com.Hotel.Module_HoTro.repository.SupportRepository;
import com.Hotel.Module_DatPhong.repository.CancellationRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class SupportService {
    private final SupportRepository repository;private final CancellationRepository customers;private final ManagementIdentityRepository identities;
    public SupportService(SupportRepository repository,CancellationRepository customers,ManagementIdentityRepository identities){this.repository=repository;this.customers=customers;this.identities=identities;}
    private long customer(Session session){
        if(session==null)throw new SupportException(401,"AUTHENTICATION_REQUIRED","Please sign in.",Map.of(),null);
        return customers.lockCustomer(session.accountId(),session.version()==null?0:session.version());
    }
    public SupportRequest create(Session session,String code,SupportRequest.Draft input,String ip){
        long customer=customer(session);var reservation=repository.owned(customer,code,true);
        if(input==null)throw new SupportException(400,"INVALID_SUPPORT_REQUEST","Request data is required.",Map.of(),null);
        var draft=input.normalized();var existing=repository.openSameType(reservation.id(),draft.type());
        if(existing.isPresent())throw new SupportException(409,"OPEN_SUPPORT_REQUEST_EXISTS","An unresolved request of this type already exists; add information to the existing request.",Map.of(),existing.get());
        return repository.create(reservation,draft,customers.customerActor(customer),ip);
    }
    public List<SupportRequest> mine(Session session,String code){long customer=customer(session);repository.owned(customer,code,false);return repository.ownedRequests(customer,code);}
    public record Inbox(List<SupportRequest> items,long nextAfterId,boolean hasMore){}
    public record Updates(List<SupportRepository.Event> items,long nextAfterEventId,boolean hasMore){}
    public Updates updates(String email,Session session,long afterEventId,int limit){
        var actor=receptionist(email,session);
        if(afterEventId<0||limit<1||limit>200)throw new SupportException(400,"INVALID_PAGE","Invalid support updates cursor or limit.",Map.of(),null);
        var events=repository.events(actor.branchId(),afterEventId,limit+1);var items=List.copyOf(events.subList(0,Math.min(limit,events.size())));
        return new Updates(items,items.isEmpty()?afterEventId:items.get(items.size()-1).eventId(),events.size()>limit);
    }
    private ManagementIdentityRepository.Operator receptionist(String email,Session session){
        var actor=identities.requireRoomOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
        if(!"RECEPTIONIST".equals(actor.role()))throw new SupportException(403,"FORBIDDEN","Branch reception access is required.",Map.of(),null);
        return actor;
    }
    public SupportRequest close(String email,Session session,long id,String ip){
        var actor=receptionist(email,session);var request=repository.lockRequest(id,null,actor.branchId());
        if("RESOLVED".equals(request.status()))return request; // A retry must not restart the customer's seven-day window.
        if(!Set.of("NEW","PROCESSING","REOPENED").contains(request.status()))throw new SupportException(409,"INVALID_SUPPORT_STATE","This request cannot be resolved.",Map.of(),null);
        return repository.transition(request,"RESOLVED",repository.now(),actor.id(),null,ip);
    }
    public SupportReply reply(String email,Session session,long id,SupportReply.Draft input,String ip){
        var actor=receptionist(email,session);var request=repository.lockRequest(id,null,actor.branchId());
        if(input==null)throw new SupportException(400,"INVALID_SUPPORT_REPLY","Reply data is required.",Map.of(),null);
        if(!Set.of("NEW","PROCESSING","REOPENED").contains(request.status()))
            throw new SupportException(409,"INVALID_SUPPORT_STATE","This request cannot receive a reply.",Map.of(),null);
        return repository.recordReply(request,actor.id(),input.normalized(),ip);
    }
    public List<SupportReply> customerReplies(Session session,long id){
        long customer=customer(session);return repository.replies(id,customer,null);
    }
    public List<SupportReply> receptionReplies(String email,Session session,long id){
        var actor=receptionist(email,session);return repository.replies(id,null,actor.branchId());
    }
    public SupportRequest reopen(Session session,long id,String reason,String ip){
        long customer=customer(session);var request=repository.lockRequest(id,customer,null);
        request.requireReopen(repository.now(),reason);
        // Sequence diagram UC13 explicitly resumes PROCESSING. Preserve the last resolution time in history.
        return repository.transition(request,"PROCESSING",request.resolvedAt(),customers.customerActor(customer),reason.strip(),ip);
    }
    public Inbox inbox(String email,Session session,long afterId,int limit){
        var actor=receptionist(email,session);
        if(afterId<0||limit<1||limit>200)throw new SupportException(400,"INVALID_PAGE","Invalid support inbox cursor or limit.",Map.of(),null);
        var found=repository.receptionRequests(actor.branchId(),afterId,limit+1);var items=List.copyOf(found.subList(0,Math.min(limit,found.size())));
        return new Inbox(items,items.isEmpty()?afterId:items.get(items.size()-1).id(),found.size()>limit);
    }
}
