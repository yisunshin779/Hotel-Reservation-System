package com.Hotel.Module_BaoTri.service;

import com.Hotel.Module_BaoTri.entity.*;
import com.Hotel.Module_BaoTri.repository.MaintenanceRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MaintenanceService {
    public record Overview(MaintenanceRoom room,List<MaintenancePeriod> periods){}
    private final MaintenanceRepository repository;
    private final ManagementIdentityRepository identities;
    public MaintenanceService(MaintenanceRepository repository,ManagementIdentityRepository identities){this.repository=repository;this.identities=identities;}
    private ManagementIdentityRepository.Operator actor(String email,JwtTokenProvider.Session session){return identities.requireMaintenanceOperator(email,session==null?null:session.accountId(),session==null?null:session.version());}
    private void scope(MaintenanceRoom room,ManagementIdentityRepository.Operator actor){
        if(!"ADMIN".equals(actor.role())&&(!Objects.equals(actor.branchId(),room.branchId())||!room.branchActive()))
            throw new MaintenanceException(403,"BRANCH_SCOPE_MISMATCH","Lễ tân chỉ xử lý phòng thuộc chi nhánh của mình.",Map.of());
    }
    private MaintenancePlan validate(MaintenancePlan plan){
        var errors=new LinkedHashMap<String,String>();
        if(plan==null)throw new MaintenanceException(400,"INVALID_MAINTENANCE","Thiếu thông tin khóa phòng.",Map.of());
        if(plan.startsOn()==null||plan.startsOn().getYear()<1||plan.startsOn().getYear()>9999)errors.put("startsOn","Ngày bắt đầu không hợp lệ.");
        if(plan.endsOn()==null||plan.endsOn().getYear()<1||plan.endsOn().getYear()>9999||plan.startsOn()!=null&&plan.endsOn().isBefore(plan.startsOn()))errors.put("endsOn","Ngày kết thúc không được trước ngày bắt đầu.");
        if(plan.reason()==null||plan.reason().isBlank())errors.put("reason","Cần lý do bảo trì.");
        if(!errors.isEmpty())throw new MaintenanceException(400,"INVALID_MAINTENANCE","Thông tin khóa phòng không hợp lệ.",Map.of("errors",errors));
        return new MaintenancePlan(plan.startsOn(),plan.endsOn(),plan.reason().strip());
    }
    private void unchanged(MaintenanceRoom before,MaintenanceRoom after){
        if(before.roomTypeId()!=after.roomTypeId()||before.branchId()!=after.branchId())throw new MaintenanceException(409,"ROOM_METADATA_CHANGED","Thông tin phòng đã đổi; vui lòng tải lại.",Map.of());
    }
    @Transactional public Overview history(long roomId,String email,JwtTokenProvider.Session session){
        var actor=actor(email,session);var room=repository.room(roomId,false);scope(room,actor);return new Overview(room,repository.history(roomId));
    }
    @Transactional public MaintenancePeriod create(long roomId,MaintenancePlan input,String email,JwtTokenProvider.Session session,String ip){
        var actor=actor(email,session);var plan=validate(input);var preview=repository.room(roomId,false);scope(preview,actor);
        repository.lockDemand(preview.roomTypeId(),plan);repository.lockType(preview.roomTypeId());
        var room=repository.room(roomId,true);unchanged(preview,room);scope(room,actor);
        if(!room.active())throw new MaintenanceException(409,"ROOM_INACTIVE","Phòng không còn hoạt động.",Map.of());
        var overlaps=repository.history(roomId).stream().filter(plan::overlaps).toList();
        if(!overlaps.isEmpty())throw new MaintenanceException(400,"MAINTENANCE_OVERLAP","Khoảng khóa trùng lịch bảo trì khác.",Map.of("conflicts",overlaps));
        var occupants=repository.occupants(roomId,plan);
        if(!occupants.isEmpty()||"OCCUPIED".equals(room.occupancy())&&plan.effectiveOn(room.today()))
            throw new MaintenanceException(409,"ROOM_OCCUPIED","Phòng có khách trong khoảng khóa; cần xử lý đổi phòng theo UC17.",Map.of("affectedBookings",occupants));
        var deficits=plan.deficits(repository.inventory(room.roomTypeId(),plan));
        if(!deficits.isEmpty())throw new MaintenanceException(409,"MAINTENANCE_CAPACITY_CONFLICT","Khóa phòng sẽ làm thiếu tồn đã được giữ hoặc xác nhận.",
            Map.of("deficitDates",deficits,"affectedBookings",repository.affected(room.roomTypeId(),deficits)));
        return repository.create(room,plan,actor.id(),ip,plan.effectiveOn(room.today()));
    }
    @Transactional public MaintenancePeriod closeEarly(long id,Long version,String email,JwtTokenProvider.Session session,String ip){
        var actor=actor(email,session);var preview=repository.period(id,false);var before=repository.room(preview.roomId(),false);scope(before,actor);
        repository.lockType(before.roomTypeId());var room=repository.room(before.id(),true);unchanged(before,room);scope(room,actor);
        var period=repository.period(id,true);
        if(version==null||version<0)throw new MaintenanceException(400,"INVALID_MAINTENANCE_VERSION","Cần phiên bản hiện tại của lịch khóa.",Map.of());
        if(period.version()!=version)throw new MaintenanceException(409,"STALE_MAINTENANCE_VERSION","Lịch khóa đã thay đổi; vui lòng tải lại.",Map.of());
        if(!period.effectiveOn(room.today()))throw new MaintenanceException(409,"MAINTENANCE_NOT_EFFECTIVE","Lịch khóa không đang hiệu lực trong ngày của chi nhánh.",Map.of());
        return repository.close(room,period,actor.id(),ip,"EARLY");
    }
    /** Per-period transaction; no guest is removed or assigned by the scheduled transition. */
    @Transactional public boolean process(long id){
        var preview=repository.period(id,false);if(!preview.active())return false;
        var before=repository.room(preview.roomId(),false);repository.lockType(before.roomTypeId());
        var room=repository.room(before.id(),true);unchanged(before,room);var period=repository.period(id,true);
        if(!period.active())return false;
        if(room.today().isAfter(period.endsOn())){repository.close(room,period,null,null,"EXPIRED");return true;}
        if(period.effectiveOn(room.today())&&period.startedAt()==null&&room.active()&&"VACANT".equals(room.occupancy())){
            repository.activate(room,period);return true;
        }
        return false;
    }
}
