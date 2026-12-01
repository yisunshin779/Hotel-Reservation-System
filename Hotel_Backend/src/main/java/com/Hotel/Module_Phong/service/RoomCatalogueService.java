package com.Hotel.Module_Phong.service;

import com.Hotel.Module_Phong.entity.*;
import com.Hotel.Module_Phong.entity.RoomCatalogue.*;
import com.Hotel.Module_Phong.repository.RoomCatalogueRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository.Operator;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoomCatalogueService {
    private final RoomCatalogueRepository rooms;private final ManagementIdentityRepository identities;
    public RoomCatalogueService(RoomCatalogueRepository rooms,ManagementIdentityRepository identities){this.rooms=rooms;this.identities=identities;}
    private Operator actor(String email,Session s){return identities.requireRoomCatalogueOperator(email,s==null?null:s.accountId(),s==null?null:s.version());}
    private void scope(Operator actor,long branch){if(!"ADMIN".equals(actor.role())&&!Objects.equals(actor.branchId(),branch))throw new RoomCatalogueException(403,"BRANCH_FORBIDDEN","Room catalogue is outside your branch.",Map.of());}
    @Transactional public List<Target> list(String email,Session session,Kind kind,long branch){var actor=actor(email,session);scope(actor,branch);return rooms.list(kind,branch);}
    @Transactional public Result deactivate(String email,Session session,Kind kind,long id){
        var actor=actor(email,session);var before=rooms.target(kind,id,false);scope(actor,before.branchId());
        if(!before.active())return new Result(kind,id,before.branchId(),false,false);
        var parents=rooms.demandParents(before.roomTypeId(),before.today(),true);rooms.lockType(before.roomTypeId());
        var target=rooms.target(kind,id,true);scope(actor,target.branchId());
        if(target.branchId()!=before.branchId()||target.roomTypeId()!=before.roomTypeId())throw new RoomCatalogueException(409,"ROOM_METADATA_CHANGED","Room metadata changed; reload and retry.",Map.of());
        if(!target.active())return new Result(kind,id,target.branchId(),false,false);
        // A newly committed reservation after the parent-lock query must be retried in parent-first order.
        if(!new HashSet<>(parents).containsAll(rooms.demandParents(target.roomTypeId(),target.today(),false)))
            throw new RoomCatalogueException(409,"RESERVATION_DEMAND_CHANGED","Reservation demand changed; retry deactivation.",Map.of());
        var blockers=kind==Kind.ROOM_TYPE?rooms.relatedType(target.id(),target.today()):rooms.assigned(target.id());
        if(!blockers.isEmpty())throw new RoomCatalogueException(409,"RELATED_RESERVATIONS","Related reservations prevent deactivation.",Map.of("affectedBookings",blockers));
        String snapshot=rooms.snapshot(target);rooms.deactivate(target);
        if(kind==Kind.ROOM){
            var deficits=rooms.deficitDates(target.roomTypeId(),target.today());
            if(!deficits.isEmpty())throw new RoomCatalogueException(409,"ROOM_CAPACITY_CONFLICT","Deactivation would leave insufficient inventory.",Map.of("deficitDates",deficits,"affectedBookings",rooms.affected(target.roomTypeId(),deficits)));
        }
        rooms.audit(target,actor.id(),snapshot);return new Result(kind,id,target.branchId(),false,true);
    }
}
