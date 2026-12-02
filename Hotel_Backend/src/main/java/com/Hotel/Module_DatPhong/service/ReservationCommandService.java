package com.Hotel.Module_DatPhong.service;

import com.Hotel.Module_DatPhong.entity.ReservationNotes;
import com.Hotel.Module_DatPhong.entity.ReservationGuestContact;
import com.Hotel.Module_DatPhong.repository.StaffReservationCommandRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC15 commands are separate from queries, as required by its class/sequence diagrams. */
@Service
public class ReservationCommandService {
    private final StaffReservationCommandRepository repository;private final ManagementIdentityRepository identities;
    public ReservationCommandService(StaffReservationCommandRepository repository,ManagementIdentityRepository identities){this.repository=repository;this.identities=identities;}
    @Transactional
    public ReservationNotes updateNotes(String email,Session session,String code,Integer expectedVersion,String notes,String ip){
        var actor=identities.requireReservationOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
        var before=repository.lockWithinScope(code,"ADMIN".equals(actor.role())?null:actor.branchId());before.requireEditable(expectedVersion);
        if(Objects.equals(before.specialRequests(),notes))return before;
        return repository.updateNotes(before,notes,actor.id(),ip);
    }
    @Transactional
    public ReservationGuestContact updateGuestContact(String email,Session session,String code,Integer expectedVersion,String name,String guestEmail,String phone,String ip){
        var actor=identities.requireReservationOperator(email,session==null?null:session.accountId(),session==null?null:session.version());
        var before=repository.lockGuestContactWithinScope(code,"ADMIN".equals(actor.role())?null:actor.branchId());
        String normalizedName=name==null?null:name.strip();String normalizedEmail=guestEmail==null||guestEmail.isBlank()?null:guestEmail.strip();
        String normalizedPhone=phone==null?null:phone.strip();before.requireEditable(expectedVersion,normalizedName,normalizedEmail,normalizedPhone);
        if(java.util.Objects.equals(before.fullName(),normalizedName)&&java.util.Objects.equals(before.email(),normalizedEmail)&&java.util.Objects.equals(before.phone(),normalizedPhone))return before;
        return repository.updateGuestContact(before,normalizedName,normalizedEmail,normalizedPhone,actor.id(),ip);
    }
}
