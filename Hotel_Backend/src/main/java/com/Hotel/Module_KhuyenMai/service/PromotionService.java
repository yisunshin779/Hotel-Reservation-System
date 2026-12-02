package com.Hotel.Module_KhuyenMai.service;

import com.Hotel.Module_KhuyenMai.entity.*;
import com.Hotel.Module_KhuyenMai.repository.PromotionManagementRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PromotionService {
    private final PromotionManagementRepository repository;
    private final ManagementIdentityRepository identities;
    public PromotionService(PromotionManagementRepository repository,ManagementIdentityRepository identities){this.repository=repository;this.identities=identities;}
    private long actor(String email,JwtTokenProvider.Session session){return identities.requireAdmin(email,session==null?null:session.accountId(),session==null?null:session.version());}
    private static boolean money(BigDecimal n){return n!=null&&n.signum()>=0&&n.scale()<=2&&n.precision()-n.scale()<=12;}
    private PromotionData validate(PromotionData d){
        if(d==null)throw invalid(Map.of("data","Promotion data is required."));
        var errors=new LinkedHashMap<String,String>();
        if(d.code()==null||d.code().isBlank()||d.code().length()>40)errors.put("code","Code is required, maximum 40 characters.");
        if(d.name()==null||d.name().isBlank()||d.name().length()>150)errors.put("name","Name is required, maximum 150 characters.");
        if(d.kind()==null)errors.put("kind","Choose PERCENT or FIXED.");
        if(!money(d.amount())||d.amount().signum()==0)errors.put("amount","Discount must be positive and valid money.");
        else if(d.kind()==PromotionData.DiscountType.PERCENT&&d.amount().compareTo(new BigDecimal("100"))>0)errors.put("amount","Percent discount cannot exceed 100.");
        if(d.maxDiscount()!=null&&!money(d.maxDiscount()))errors.put("maxDiscount","Maximum discount must be valid nonnegative money.");
        if(d.startsAt()==null)errors.put("startsAt","Start time is required.");
        if(d.endsAt()==null||d.startsAt()!=null&&!d.endsAt().isAfter(d.startsAt()))errors.put("endsAt","End time must be after start time.");
        if(d.maxUses()!=null&&d.maxUses()<=0)errors.put("maxUses","Total use limit must be positive.");
        if(d.perCustomerLimit()!=null&&d.perCustomerLimit()<=0)errors.put("perCustomerLimit","Per-customer limit must be positive.");
        var c=d.condition()==null?new PromotionCondition(BigDecimal.ZERO,1,Set.of(),"ALL_CUSTOMERS"):d.condition();
        BigDecimal min=c.minOrder()==null?BigDecimal.ZERO:c.minOrder();int nights=c.minNights()==null?1:c.minNights();
        var rooms=c.roomTypeIds()==null?Set.<Long>of():c.roomTypeIds();
        if(!money(min))errors.put("condition.minOrder","Minimum order must be valid nonnegative money.");
        if(nights<=0)errors.put("condition.minNights","Minimum nights must be positive.");
        if(rooms.stream().anyMatch(id->id==null||id<=0))errors.put("condition.roomTypeIds","Room type ID is invalid.");
        String scope=c.customerScope()==null||c.customerScope().isBlank()?"ALL_CUSTOMERS":c.customerScope().strip().toUpperCase(Locale.ROOT);
        if(!Set.of("ALL_CUSTOMERS","FIRST_TIME_CUSTOMERS","RETURNING_CUSTOMERS","FREQUENT_CUSTOMERS","VIP").contains(scope))
            errors.put("condition.customerScope","Choose ALL_CUSTOMERS, FIRST_TIME_CUSTOMERS, RETURNING_CUSTOMERS, FREQUENT_CUSTOMERS or VIP.");
        if(!errors.isEmpty())throw invalid(errors);
        return new PromotionData(d.code().strip(),d.name().strip(),d.kind(),d.amount(),d.maxDiscount(),d.startsAt(),d.endsAt(),d.maxUses(),d.perCustomerLimit(),new PromotionCondition(min,nights,Set.copyOf(rooms),scope));
    }
    private static PromotionManagementException invalid(Map<String,String> fields){return new PromotionManagementException(400,"INVALID_PROMOTION","Thông tin khuyến mãi không hợp lệ.",fields);}
    private Promotion locked(long id,Long version){
        if(version==null||version<0)throw invalid(Map.of("expectedVersion","Cần phiên bản hiện tại."));
        var p=repository.find(id,true);if(p.version()!=version)throw new PromotionManagementException(409,"STALE_PROMOTION_VERSION","Mã đã thay đổi; vui lòng tải lại.",Map.of());return p;
    }
    private <T>T unique(Supplier<T> action){
        try{return action.get();}catch(DataIntegrityViolationException ex){
            if(ex.getMostSpecificCause() instanceof java.sql.SQLException sql&&"23505".equals(sql.getSQLState())&&sql.getMessage().contains("promotions_code_key"))
                throw new PromotionManagementException(409,"PROMOTION_CODE_EXISTS","Mã khuyến mãi đã tồn tại.",Map.of("code","Mã đã tồn tại."));
            throw ex;
        }
    }
    @Transactional public List<Promotion> list(String email,JwtTokenProvider.Session session){actor(email,session);return repository.list();}
    @Transactional public Promotion get(long id,String email,JwtTokenProvider.Session session){actor(email,session);return repository.find(id,false);}
    @Transactional public Promotion create(PromotionData input,String email,JwtTokenProvider.Session session,String ip){
        long actor=actor(email,session);var data=validate(input);repository.requireRoomTypes(data.condition().roomTypeIds());return unique(()->repository.create(data,actor,ip));
    }
    @Transactional public Promotion update(long id,Long version,PromotionData input,String email,JwtTokenProvider.Session session,String ip){
        long actor=actor(email,session);var before=locked(id,version);var data=validate(input);var forbidden=before.forbiddenChanges(data);
        if(!forbidden.isEmpty()){
            var errors=new LinkedHashMap<String,String>();for(String field:forbidden)errors.put(field,"Mã đã dùng chỉ được sửa thời hạn và tổng lượt.");
            throw new PromotionManagementException(409,"USED_PROMOTION_RESTRICTED","Không được sửa các trường này của mã đã dùng.",errors);
        }
        if(!before.isUsed())repository.requireRoomTypes(data.condition().roomTypeIds());
        return unique(()->repository.update(before,data,actor,ip));
    }
    @Transactional public Promotion status(long id,Long version,Promotion.Status status,String email,JwtTokenProvider.Session session,String ip){
        long actor=actor(email,session);if(status==null)throw invalid(Map.of("status","Cần chọn ACTIVE hoặc SUSPENDED."));var before=locked(id,version);
        return before.status()==status?before:repository.status(before,status,actor,ip);
    }
    @Transactional public void delete(long id,Long version,String email,JwtTokenProvider.Session session,String ip){
        long actor=actor(email,session);var before=locked(id,version);
        if(before.isUsed())throw new PromotionManagementException(409,"PROMOTION_ALREADY_USED","Mã đã có lượt sử dụng; chỉ được ngừng áp dụng.",Map.of());
        repository.delete(before,actor,ip);
    }
}
