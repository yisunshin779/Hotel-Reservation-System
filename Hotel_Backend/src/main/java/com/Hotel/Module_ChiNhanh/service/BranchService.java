package com.Hotel.Module_ChiNhanh.service;

import com.Hotel.Module_ChiNhanh.entity.*;
import com.Hotel.Module_ChiNhanh.repository.BranchRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.Hotel.Module_DatPhong.entity.BookingReadException;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BranchService {
    /** Upper bound of reservations returned with a refused deactivation; affectedBookingCount gives the full count. */
    public static final int MAX_LISTED_RESERVATIONS=200;
    private final BranchRepository repository;private final ManagementIdentityRepository identities;
    public BranchService(BranchRepository repository,ManagementIdentityRepository identities){this.repository=repository;this.identities=identities;}
    private long actor(String email,JwtTokenProvider.Session session){return identities.requireAdmin(email,session==null?null:session.accountId(),session==null?null:session.version());}
    private BranchRepository.Information normalized(BranchRepository.Information i){
        var errors=new LinkedHashMap<String,String>();
        if(i==null || i.name()==null || i.name().isBlank() || i.name().length()>160)errors.put("name","Tên chi nhánh bắt buộc, tối đa 160 ký tự.");
        if(i==null || i.address()==null || i.address().isBlank())errors.put("address","Địa chỉ bắt buộc.");
        if(i==null || i.city()==null || i.city().isBlank() || i.city().length()>100)errors.put("city","Thành phố bắt buộc, tối đa 100 ký tự.");
        if(i==null || i.phone()==null || i.phone().length()>25 || !i.phone().matches("^\\+?[0-9][0-9 ().-]{7,24}$"))errors.put("phone","Số điện thoại liên hệ không hợp lệ.");
        if(i==null || i.checkinTime()==null)errors.put("checkinTime","Giờ nhận phòng bắt buộc.");
        if(i==null || i.checkoutTime()==null)errors.put("checkoutTime","Giờ trả phòng bắt buộc.");
        if(!errors.isEmpty())throw new BranchValidationException(400,errors);
        return new BranchRepository.Information(i.name().strip(),i.address().strip(),i.city().strip(),i.phone().strip(),i.checkinTime(),i.checkoutTime());
    }
    private RuntimeException duplicate(DataIntegrityViolationException ex){
        if(ex.getMostSpecificCause() instanceof java.sql.SQLException sql && "23505".equals(sql.getSQLState())
                && (sql.getMessage().contains("uq_branches_name_normalized") || sql.getMessage().contains("branches_name_key")))
            return new BranchValidationException(409,Map.of("name","Tên chi nhánh đã tồn tại."));
        return ex;
    }
    @Transactional
    public List<Branch> list(String email,JwtTokenProvider.Session session){actor(email,session);return repository.list();}
    @Transactional
    public Branch get(long id,String email,JwtTokenProvider.Session session){actor(email,session);return repository.find(id,false);}
    @Transactional
    public Branch create(BranchRepository.Information information,String email,JwtTokenProvider.Session session){
        var values=normalized(information);long actor=actor(email,session);
        try{return repository.create(values,actor);}catch(DataIntegrityViolationException ex){throw duplicate(ex);}
    }
    @Transactional
    public Branch update(long id,Long expectedVersion,BranchRepository.Information information,String email,JwtTokenProvider.Session session){
        var values=normalized(information);if(expectedVersion==null || expectedVersion<0)throw new BranchValidationException(400,Map.of("expectedVersion","Cần phiên bản chi nhánh hiện tại."));
        long actor=actor(email,session);var before=repository.find(id,true);
        if(before.version()!=expectedVersion)throw new BookingReadException(409,"STALE_BRANCH_VERSION","Chi nhánh đã thay đổi; vui lòng tải lại.");
        try{return repository.update(before,values,actor);}catch(DataIntegrityViolationException ex){throw duplicate(ex);}
    }
    @Transactional
    public Branch deactivate(long id,Long expectedVersion,String email,JwtTokenProvider.Session session){
        long actor=actor(email,session);var before=repository.find(id,true);
        if(!before.active())return before;
        if(expectedVersion==null||expectedVersion<0)throw new BranchValidationException(400,Map.of("expectedVersion","Cần phiên bản chi nhánh hiện tại."));
        if(before.version()!=expectedVersion)throw new BookingReadException(409,"STALE_BRANCH_VERSION","Chi nhánh đã thay đổi; vui lòng tải lại.");
        // The branch row is locked FOR UPDATE above; V35's guard takes FOR SHARE on it before a reservation is
        // created, so the list cannot miss a booking committed while this request runs.
        // The decision, the total and the listed rows come from one statement (one snapshot, one fixed instant).
        var blocking=repository.reservationsBlockingDeactivation(id,MAX_LISTED_RESERVATIONS);
        if(blocking.total()>0)throw new BranchDeactivationBlockedException(blocking.listed(),blocking.total());
        return repository.deactivate(before,actor);
    }
}
