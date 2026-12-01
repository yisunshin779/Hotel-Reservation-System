package com.Hotel.Module_DichVu.service;

import com.Hotel.Module_DichVu.entity.*;
import com.Hotel.Module_DichVu.repository.ServiceCatalogueRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import com.Hotel.Module_DatPhong.entity.BookingReadException;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ServiceCatalogueService {
    private final ServiceCatalogueRepository repository;private final ManagementIdentityRepository identities;
    public ServiceCatalogueService(ServiceCatalogueRepository repository,ManagementIdentityRepository identities){this.repository=repository;this.identities=identities;}
    private long actor(String email,JwtTokenProvider.Session session){return identities.requireAdmin(email,session==null?null:session.accountId(),session==null?null:session.version());}
    private boolean validPrice(BigDecimal price){return price!=null && price.signum()>=0 && price.scale()<=2 && price.precision()-price.scale()<=12;}
    private ServiceOffering locked(long id,Long version){
        if(version==null || version<0)throw new CatalogueValidationException(400,Map.of("expectedVersion","Cần phiên bản hiện tại của dịch vụ."));
        var offering=repository.find(id,true);
        if(offering.version()!=version)throw new BookingReadException(409,"STALE_SERVICE_VERSION","Dịch vụ đã thay đổi; vui lòng tải lại.");
        return offering;
    }
    @Transactional public List<ServiceOffering> list(long branch,String category,String email,JwtTokenProvider.Session session){actor(email,session);return repository.list(branch,category==null||category.isBlank()?null:category.strip());}
    @Transactional public ServiceOffering get(long id,String email,JwtTokenProvider.Session session){actor(email,session);return repository.find(id,false);}
    @Transactional public ServiceOffering create(long branch,String name,String category,String unit,BigDecimal price,String email,JwtTokenProvider.Session session){
        long actor=actor(email,session);var errors=new LinkedHashMap<String,String>();
        if(name==null || name.isBlank() || name.length()>140)errors.put("name","Tên bắt buộc, tối đa 140 ký tự.");
        if(category==null || category.isBlank() || category.length()>90)errors.put("category","Nhóm bắt buộc, tối đa 90 ký tự.");
        if(unit==null || unit.isBlank() || unit.length()>30)errors.put("unit","Đơn vị tính bắt buộc, tối đa 30 ký tự.");
        if(!validPrice(price))errors.put("price","Đơn giá không âm, tối đa 12 chữ số nguyên và 2 chữ số thập phân.");
        if(!errors.isEmpty())throw new CatalogueValidationException(400,errors);
        repository.requireBranch(branch);
        try{return repository.create(branch,name.strip(),category.strip(),unit.strip(),price,actor);}catch(DataIntegrityViolationException ex){
            if(ex.getMostSpecificCause() instanceof java.sql.SQLException sql && "23505".equals(sql.getSQLState())
                    && (sql.getMessage().contains("uq_services_normalized_name") || sql.getMessage().contains("services_branch_id_category_name_key")))
                throw new CatalogueValidationException(409,Map.of("name","Tên dịch vụ đã tồn tại trong nhóm của chi nhánh."));
            throw ex;
        }
    }
    @Transactional public ServiceOffering price(long id,Long version,BigDecimal price,String email,JwtTokenProvider.Session session){
        long actor=actor(email,session);if(!validPrice(price))throw new CatalogueValidationException(400,Map.of("price","Đơn giá không hợp lệ."));
        var before=locked(id,version);return repository.price(before,price,actor);
    }
    @Transactional public ServiceOffering stop(long id,Long version,String email,JwtTokenProvider.Session session){
        long actor=actor(email,session);var before=locked(id,version);return before.active()?repository.stop(before,actor):before;
    }
    @Transactional public void delete(long id,Long version,String email,JwtTokenProvider.Session session){
        long actor=actor(email,session);var before=locked(id,version);
        if(repository.used(id))throw new BookingReadException(409,"SERVICE_ALREADY_USED","Dịch vụ đã từng sử dụng; hãy ngừng cung cấp để giữ lịch sử.");
        repository.delete(before,actor);
    }
}
