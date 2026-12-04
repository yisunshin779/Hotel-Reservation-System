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
    @Transactional public Detail detail(String email,Session session,Kind kind,long id){var actor=actor(email,session);var target=rooms.target(kind,id,false);scope(actor,target.branchId());return rooms.detail(kind,id);}
    private void version(Long expected,Target target){if(expected==null||expected<0)throw new RoomCatalogueException(400,"VERSION_REQUIRED","Expected version is required for editing.",Map.of());if(expected!=target.version())throw new RoomCatalogueException(409,"STALE_ROOM_CATALOGUE","Room data changed; reload before editing.",Map.of());}
    private void demandUnchanged(Target target,List<Long> parents){if(!new HashSet<>(parents).containsAll(rooms.demandParents(target.roomTypeId(),target.today(),false)))throw new RoomCatalogueException(409,"RESERVATION_DEMAND_CHANGED","Reservation demand changed; retry.",Map.of());}
    private RoomCatalogueException duplicate(String field){return new RoomCatalogueException(409,field.equals("roomNumber")?"ROOM_NUMBER_USED":"ROOM_TYPE_NAME_USED",field.equals("roomNumber")?"Số phòng đã được sử dụng trong chi nhánh này":"Room type name is already used in this branch.",Map.of("errors",Map.of(field,"Already used in this branch.")));}
    private long write(java.util.function.LongSupplier operation,String field){try{return operation.getAsLong();}catch(org.springframework.dao.DataIntegrityViolationException conflict){if(conflict.getMostSpecificCause() instanceof java.sql.SQLException sql&&"23505".equals(sql.getSQLState()))throw duplicate(field);throw conflict;}}
    @Transactional public Detail createType(String email,Session session,long branch,TypeDraft input){
        var actor=actor(email,session);scope(actor,branch);rooms.requireBranch(branch);var d=RoomDrafts.type(input);
        if(rooms.nameUsed(branch,d.name(),0))throw duplicate("name");
        long id=write(()->rooms.saveType(branch,null,d),"name");var target=rooms.target(Kind.ROOM_TYPE,id,false);rooms.auditSaved(target,actor.id(),null,true);return rooms.detail(Kind.ROOM_TYPE,id);
    }
    @Transactional public Detail updateType(String email,Session session,long id,TypeDraft input){
        var actor=actor(email,session);var d=RoomDrafts.type(input);var before=rooms.target(Kind.ROOM_TYPE,id,false);scope(actor,before.branchId());
        var parents=rooms.demandParents(id,before.today(),true);rooms.lockType(id);var target=rooms.target(Kind.ROOM_TYPE,id,true);scope(actor,target.branchId());version(d.expectedVersion(),target);demandUnchanged(target,parents);
        var current=rooms.detail(Kind.ROOM_TYPE,id).roomType();
        if(current.equals(d))return rooms.detail(Kind.ROOM_TYPE,id);
        if(rooms.nameUsed(target.branchId(),d.name(),id))throw duplicate("name");
        if(d.capacity()<current.capacity()){
            var affected=rooms.capacityConflicts(id,d.capacity(),target.today());
            if(!affected.isEmpty())throw new RoomCatalogueException(409,"ROOM_TYPE_CAPACITY_CONFLICT","New capacity cannot accommodate existing reservations.",Map.of("affectedBookings",affected));
        }
        String snapshot=rooms.snapshot(target);write(()->rooms.saveType(target.branchId(),id,d),"name");rooms.auditSaved(target,actor.id(),snapshot,false);return rooms.detail(Kind.ROOM_TYPE,id);
    }
    private Target destination(RoomDraft draft,long branch){var type=rooms.target(Kind.ROOM_TYPE,draft.roomTypeId(),false);if(type.branchId()!=branch)throw new RoomCatalogueException(403,"BRANCH_FORBIDDEN","Destination room type is outside the room branch.",Map.of());if(!type.active())throw new RoomCatalogueException(409,"ROOM_TYPE_INACTIVE","Destination room type is inactive.",Map.of());return type;}
    @Transactional public Detail createRoom(String email,Session session,long branch,RoomDraft input){
        var actor=actor(email,session);scope(actor,branch);rooms.requireBranch(branch);var d=RoomDrafts.room(input);destination(d,branch);rooms.lockType(d.roomTypeId());destination(d,branch);
        if(rooms.numberUsed(branch,d.roomNumber(),0))throw duplicate("roomNumber");
        long id=write(()->rooms.saveRoom(branch,null,d),"roomNumber");var target=rooms.target(Kind.ROOM,id,false);rooms.auditSaved(target,actor.id(),null,true);return rooms.detail(Kind.ROOM,id);
    }
    @Transactional public Detail updateRoom(String email,Session session,long id,RoomDraft input){
        var actor=actor(email,session);var d=RoomDrafts.room(input);var before=rooms.target(Kind.ROOM,id,false);scope(actor,before.branchId());
        if(d.roomTypeId()!=before.roomTypeId())destination(d,before.branchId());
        var parents=rooms.demandParents(before.roomTypeId(),before.today(),true);
        java.util.stream.Stream.of(before.roomTypeId(),d.roomTypeId()).distinct().sorted().forEach(rooms::lockType);
        var target=rooms.target(Kind.ROOM,id,true);scope(actor,target.branchId());
        if(target.roomTypeId()!=before.roomTypeId()||target.branchId()!=before.branchId())throw new RoomCatalogueException(409,"ROOM_METADATA_CHANGED","Room type changed; reload and retry.",Map.of());
        version(d.expectedVersion(),target);demandUnchanged(target,parents);
        if(rooms.detail(Kind.ROOM,id).room().equals(d))return rooms.detail(Kind.ROOM,id);
        if(rooms.numberUsed(target.branchId(),d.roomNumber(),id))throw duplicate("roomNumber");
        if(d.roomTypeId()!=target.roomTypeId()){
            destination(d,target.branchId());
            if(rooms.hasRoomHistory(id))throw new RoomCatalogueException(409,"ROOM_TYPE_HISTORY_LOCKED","Assignment history fixes this room's type.",Map.of("errors",Map.of("roomTypeId","Room has assignment history.")));
        }
        String snapshot=rooms.snapshot(target);write(()->rooms.saveRoom(target.branchId(),id,d),"roomNumber");
        if(d.roomTypeId()!=target.roomTypeId()&&target.active()){
            var deficits=rooms.deficitDates(target.roomTypeId(),target.today());
            if(!deficits.isEmpty())throw new RoomCatalogueException(409,"ROOM_CAPACITY_CONFLICT","Changing this room type would leave insufficient inventory.",Map.of("deficitDates",deficits,"affectedBookings",rooms.affected(target.roomTypeId(),deficits)));
        }
        rooms.auditSaved(target,actor.id(),snapshot,false);return rooms.detail(Kind.ROOM,id);
    }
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
