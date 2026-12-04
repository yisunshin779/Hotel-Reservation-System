package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.dto.SearchRequestDTO;
import com.Hotel.Module_DatPhong.entity.*;
import com.Hotel.Module_DatPhong.repository.*;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoomTypeDetailService {
    private final RoomTypeDetailRepository details;
    private final RoomSearchRepository search;
    private final CancellationPolicyRepository policies;
    private final StayLengthPolicy length;
    public RoomTypeDetailService(RoomTypeDetailRepository details,RoomSearchRepository search,CancellationPolicyRepository policies,StayLengthPolicy length){
        this.details=details;this.search=search;this.policies=policies;this.length=length;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public RoomTypeDetail detail(String reference,LocalDate from,LocalDate to,int adults,int children,Integer rooms,int reviewPage){
        var request=new SearchRequestDTO(from,to,adults,children,rooms,null,reference,null,null,List.of(),null);
        if(reviewPage<1)throw new IllegalArgumentException("Trang đánh giá không hợp lệ.");
        length.require(from,to);
        long id=Long.parseLong(reference.substring(6));
        var type=details.metadata(id);
        int quantity=rooms==null?(int)(((long)adults+children+type.capacity()-1)/type.capacity()):rooms;
        var quote=details.quote(type,from,to,quantity);
        boolean available=quote.available()>=quantity && (long)quantity*type.capacity()>=(long)adults+children;
        var suggestions=available?List.<RoomOffer>of():search.search(new RoomSearchCriteria(from,to,adults,children,rooms,
                type.branchId(),null,null,null,List.of(),null)).stream().filter(offer->offer.roomTypeId()!=id).toList();
        return new RoomTypeDetail(type,quote,available,policies.policy(id).orElse(null),details.reviews(id,reviewPage),suggestions);
    }
}
