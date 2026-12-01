package com.Hotel.Module_HoTro.repository;

import com.Hotel.Module_HoTro.entity.SupportRequest;
import com.Hotel.Module_HoTro.entity.SupportReply;
import java.util.List;
import java.util.Optional;

public interface SupportRepository {
    record Reservation(long id,String code,long customerId,long branchId){}
    Reservation owned(long customer,String code,boolean lock);
    Optional<Long> openSameType(long reservation,SupportRequest.Type type);
    SupportRequest create(Reservation reservation,SupportRequest.Draft draft,long actor,String ip);
    List<SupportRequest> ownedRequests(long customer,String code);
    List<SupportRequest> receptionRequests(long branch,long afterId,int limit);
    SupportRequest lockRequest(long id,Long customer,Long branch);
    java.time.Instant now();
    SupportRequest transition(SupportRequest before,String status,java.time.Instant resolvedAt,long actor,String reason,String ip);
    SupportReply recordReply(SupportRequest before,long actor,String message,String ip);
    List<SupportReply> replies(long requestId,Long customer,Long branch);
    record Event(long eventId,long requestId,String action,String status,String reason,java.time.Instant recordedAt){}
    List<Event> events(long branch,long afterEventId,int limit);
}
