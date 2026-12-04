package com.Hotel.Module_Phong.repository;

import com.Hotel.Module_Phong.entity.RoomCatalogue.*;
import java.time.LocalDate;
import java.util.List;

public interface RoomCatalogueRepository {
    Target target(Kind kind,long id,boolean lock);
    List<Target> list(Kind kind,long branch);
    List<Long> demandParents(long type,LocalDate today,boolean lock);
    void lockType(long type);
    List<Booking> relatedType(long type,LocalDate today);
    List<Booking> assigned(long room);
    List<LocalDate> deficitDates(long type,LocalDate today);
    List<Booking> affected(long type,List<LocalDate> dates);
    String snapshot(Target target);
    void deactivate(Target target);
    void audit(Target target,long actor,String before);
    void requireBranch(long branch);
    Detail detail(Kind kind,long id);
    boolean nameUsed(long branch,String name,long except);
    boolean numberUsed(long branch,String number,long except);
    boolean hasRoomHistory(long room);
    List<Booking> capacityConflicts(long type,int capacity,LocalDate today);
    long saveType(long branch,Long id,TypeDraft draft);
    long saveRoom(long branch,Long id,RoomDraft draft);
    void auditSaved(Target target,long actor,String before,boolean created);
}
