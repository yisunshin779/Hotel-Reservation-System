package com.Hotel.Module_CheckInCheckOut.service;

import com.Hotel.Module_CheckInCheckOut.entity.*;
import com.Hotel.Module_CheckInCheckOut.repository.*;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.exception.AccountAccessDeniedException;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC21 application operations; domain owns room state, repositories own persistence. */
@Service
@Transactional
public class HousekeepingService {
    public record RoomView(long roomId,String roomNumber,int floor,String occupancy,
        RoomCleaningStatus cleaningStatus,int version,boolean maintained,HousekeepingRoom.Status status) {}
    public record Result(RoomCleaningStatus cleaningStatus,int version,boolean changed) {}
    public record IssuePage(List<RoomIssue> items,long nextAfterId,boolean hasMore) {}
    private final HousekeepingRoomRepository rooms;
    private final RoomStatusLogRepository logs;
    private final RoomIssueRepository issues;
    private final JdbcHousekeepingAssignmentRepository assignments;
    private final ManagementIdentityRepository identities;
    public HousekeepingService(HousekeepingRoomRepository rooms,RoomStatusLogRepository logs,
            RoomIssueRepository issues,JdbcHousekeepingAssignmentRepository assignments,ManagementIdentityRepository identities){
        this.rooms=rooms;this.logs=logs;this.issues=issues;this.assignments=assignments;this.identities=identities;
    }
    private ManagementIdentityRepository.Operator actor(String email,Session session,String required){
        try {
            var actor=identities.requireRoomOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
            if(required!=null&&!required.equals(actor.role()))throw new StayException(403,"FORBIDDEN","Insufficient room permissions.");
            return actor;
        } catch(AccountAccessDeniedException ex){throw new StayException(403,ex.code(),ex.getMessage());}
    }
    private RoomView view(HousekeepingRoom r){return new RoomView(r.id(),r.number(),r.floor(),r.occupancy(),r.cleaning(),r.version(),r.maintained(),r.status());}
    public List<RoomView> rooms(String email,RoomCleaningStatus cleaning){return rooms(email,null,null,cleaning,null);}
    public List<RoomView> rooms(String email,Session session,Integer floor,RoomCleaningStatus cleaning,HousekeepingRoom.Status status){
        var actor=actor(email,session,null);
        return rooms.list(actor.branchId(),floor,cleaning).stream().filter(r->status==null||r.status()==status)
            .sorted(Comparator.comparingInt((HousekeepingRoom r)->r.status()==HousekeepingRoom.Status.PENDING_CLEANING?0:1)
                .thenComparingInt(HousekeepingRoom::floor).thenComparing(HousekeepingRoom::number).thenComparingLong(HousekeepingRoom::id))
            .map(this::view).toList();
    }
    public RoomView room(long id,String email){return room(id,email,null);}
    public RoomView room(long id,String email,Session session){return view(rooms.find(id,actor(email,session,null).branchId(),false));}
    public List<JdbcHousekeepingAssignmentRepository.Worker> workers(String email,Session session){
        var caller=actor(email,session,"RECEPTIONIST");
        return assignments.workers(caller.branchId());
    }
    public List<JdbcHousekeepingAssignmentRepository.Assignment> assignments(String email,Session session){
        var caller=actor(email,session,null);
        return assignments.list(caller.branchId(),"HOUSEKEEPING".equals(caller.role())?caller.id():null);
    }
    public void assign(long roomId,long workerId,int expectedVersion,String email,Session session,String ip){
        var caller=actor(email,session,"RECEPTIONIST");
        if(expectedVersion<0)throw new StayException(400,"INVALID_ROOM_VERSION","Phiên bản phòng không hợp lệ.");
        var room=rooms.find(roomId,caller.branchId(),true);
        room.requireCleanable();
        if(room.cleaning()==RoomCleaningStatus.CLEANING)throw StayException.conflict("CLEANING_ALREADY_STARTED","Không thể đổi nhân viên khi phòng đang dọn.");
        if(room.version()!=expectedVersion)throw StayException.conflict("STALE_CLEANING_STATUS","Trạng thái phòng đã thay đổi; hãy tải lại.");
        if(!assignments.validWorker(caller.branchId(),workerId))throw new StayException(400,"INVALID_HOUSEKEEPER","Nhân viên dọn phòng không thuộc chi nhánh này hoặc không còn hoạt động.");
        if(room.cleaning()==RoomCleaningStatus.READY){
            rooms.saveWithVersion(room,RoomCleaningStatus.DIRTY);
            logs.add(new RoomStatusLog(roomId,caller.id(),RoomCleaningStatus.READY,RoomCleaningStatus.DIRTY,room.version(),room.version()+1,ip));
            room=rooms.find(roomId,caller.branchId(),true);
        }
        assignments.assign(room,workerId,caller.id());
    }
    public Result update(long id,RoomCleaningStatus expected,int version,RoomCleaningStatus target,String email){return update(id,expected,version,target,email,null,null);}
    public Result update(long id,RoomCleaningStatus expected,int version,RoomCleaningStatus target,String email,Session session,String ip){
        var actor=actor(email,session,"HOUSEKEEPING");
        if(expected==null||target==null||version<0)throw new StayException(400,"INVALID_CLEANING_REQUEST","Status and nonnegative version are required.");
        if(expected.next()!=target)throw StayException.conflict("INVALID_CLEANING_TRANSITION","Cleaning must follow DIRTY -> CLEANING -> READY");
        var room=rooms.find(id,actor.branchId(),true);room.requireCleanable();
        var assigned=assignments.assignee(id);
        if(assigned!=null&&assigned!=actor.id())throw new StayException(403,"HOUSEKEEPING_NOT_ASSIGNED","Phòng này đã được giao cho nhân viên khác.");
        if(room.version()==version&&room.cleaning()==expected){
            rooms.saveWithVersion(room,target);
            logs.add(new RoomStatusLog(id,actor.id(),expected,target,version,version+1,ip));
            if(target==RoomCleaningStatus.CLEANING)assignments.started(id,actor.id());
            if(target==RoomCleaningStatus.READY)assignments.completed(id,actor.id());
            return new Result(target,version+1,true);
        }
        if(room.version()==version+1&&room.cleaning()==target&&logs.appliedStep(id,expected,version,target,actor.id()))
            return new Result(target,room.version(),false);
        throw StayException.conflict("STALE_CLEANING_STATUS","Room status changed; reload before retrying.");
    }
    public RoomIssue reportIssue(long id,String note,String email,Session session,String ip){
        var actor=actor(email,session,"HOUSEKEEPING");
        if(note==null||note.isBlank())throw new StayException(400,"INVALID_ISSUE_NOTE","A room issue description is required.");
        var room=rooms.find(id,actor.branchId(),true);room.requireIssueReport();
        var assigned=assignments.assignee(id);
        if(assigned!=null&&assigned!=actor.id())throw new StayException(403,"HOUSEKEEPING_NOT_ASSIGNED","Phòng này đã được giao cho nhân viên khác.");
        return issues.add(room,actor.id(),note.strip(),ip);
    }
    public IssuePage issues(String email,Session session,long afterId,int limit){
        var actor=actor(email,session,"RECEPTIONIST");
        if(afterId<0||limit<1||limit>200)throw new StayException(400,"INVALID_PAGE","afterId must be nonnegative and limit between 1 and 200.");
        var found=issues.findByBranch(actor.branchId(),afterId,limit+1);
        var items=List.copyOf(found.subList(0,Math.min(limit,found.size())));
        return new IssuePage(items,items.isEmpty()?afterId:items.get(items.size()-1).id(),found.size()>limit);
    }
}
