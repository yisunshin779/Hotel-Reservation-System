package com.Hotel.Module_GiaPhong.service;

import com.Hotel.Module_GiaPhong.entity.*;
import com.Hotel.Module_GiaPhong.repository.PriceRuleRepository;
import com.Hotel.Module_TaiKhoan.repository.ManagementIdentityRepository;
import com.Hotel.Module_TaiKhoan.security.JwtTokenProvider;
import java.time.YearMonth;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PriceManagementService {
    public record Overview(PriceRoomType roomType,List<SeasonalPriceRule> rules){}
    public record Calendar(PriceRoomType roomType,YearMonth month,List<SeasonalPriceRule.Night> nights){}
    private final PriceRuleRepository repository;
    private final ManagementIdentityRepository identities;
    public PriceManagementService(PriceRuleRepository repository,ManagementIdentityRepository identities){this.repository=repository;this.identities=identities;}
    private long actor(String email,JwtTokenProvider.Session session){return identities.requireAdmin(email,session==null?null:session.accountId(),session==null?null:session.version());}
    private PriceRuleData validate(PriceRuleData d){
        if(d==null)throw invalid(Map.of("data","Thiếu dữ liệu quy tắc giá."));
        var errors=new LinkedHashMap<String,String>();
        if(d.name()==null||d.name().isBlank()||d.name().length()>140)errors.put("name","Tên mùa bắt buộc, tối đa 140 ký tự.");
        if(d.startsOn()==null||d.startsOn().getYear()<1||d.startsOn().getYear()>9999)errors.put("startsOn","Ngày bắt đầu không hợp lệ.");
        if(d.endsOn()==null||d.endsOn().getYear()<1||d.endsOn().getYear()>9999||d.startsOn()!=null&&d.endsOn().isBefore(d.startsOn()))
            errors.put("endsOn","Kết thúc không được trước bắt đầu; được phép cùng ngày.");
        var price=d.nightlyPrice();
        if(price==null||price.signum()<=0||price.scale()>2||price.precision()-price.scale()>12)
            errors.put("nightlyPrice","Giá mỗi đêm phải dương, tối đa 12 chữ số nguyên và 2 chữ số thập phân.");
        if(d.priority()==null)errors.put("priority","Thiếu mức ưu tiên.");
        if(!errors.isEmpty())throw invalid(errors);
        return new PriceRuleData(d.name().strip(),d.startsOn(),d.endsOn(),d.nightlyPrice(),d.priority());
    }
    private static PriceManagementException invalid(Map<String,String> fields){return new PriceManagementException(400,"INVALID_PRICE_RULE","Thông tin giá theo mùa không hợp lệ.",fields,List.of());}
    private SeasonalPriceRule locked(long roomType,long id,Long version){
        if(version==null||version<0)throw invalid(Map.of("expectedVersion","Cần phiên bản hiện tại của quy tắc."));
        var rule=repository.find(roomType,id,true);
        if(rule.version()!=version)throw new PriceManagementException(409,"STALE_PRICE_RULE_VERSION","Quy tắc đã thay đổi; vui lòng tải lại.",Map.of(),List.of());
        return rule;
    }
    private void noOverlap(long roomType,Long except,PriceRuleData data){
        var conflicts=repository.list(roomType).stream().filter(r->r.status()==SeasonalPriceRule.RuleStatus.ACTIVE)
            .filter(r->except==null||r.id()!=except).filter(r->r.overlaps(data)).toList();
        if(!conflicts.isEmpty())throw new PriceManagementException(409,"PRICE_RULE_OVERLAP","Chồng lấn quy tắc cùng mức ưu tiên.",Map.of("dates","Khoảng ngày bị chồng lấn."),conflicts);
    }
    @Transactional public Overview overview(long roomType,String email,JwtTokenProvider.Session session){
        actor(email,session);var type=repository.roomType(roomType,false);return new Overview(type,repository.list(roomType));
    }
    @Transactional public SeasonalPriceRule create(long roomType,PriceRuleData input,String email,JwtTokenProvider.Session session,String ip){
        long actor=actor(email,session);var data=validate(input);repository.roomType(roomType,true);noOverlap(roomType,null,data);
        return repository.create(roomType,data,null,actor,ip);
    }
    @Transactional public SeasonalPriceRule edit(long roomType,long id,Long version,PriceRuleData input,String email,JwtTokenProvider.Session session,String ip){
        long actor=actor(email,session);var data=validate(input);repository.roomType(roomType,true);var before=locked(roomType,id,version);
        if(before.status()!=SeasonalPriceRule.RuleStatus.ACTIVE)
            throw new PriceManagementException(409,"PRICE_RULE_NOT_ACTIVE","Bản quy tắc đã ngưng hoặc hết hạn được giữ làm lịch sử; hãy tạo quy tắc mới.",Map.of(),List.of());
        noOverlap(roomType,id,data);
        repository.retireForReplacement(before,actor,ip);return repository.create(roomType,data,id,actor,ip);
    }
    @Transactional public SeasonalPriceRule stop(long roomType,long id,Long version,String email,JwtTokenProvider.Session session,String ip){
        long actor=actor(email,session);repository.roomType(roomType,true);var before=locked(roomType,id,version);
        return before.status()==SeasonalPriceRule.RuleStatus.ACTIVE?repository.stop(before,actor,ip):before;
    }
    @Transactional public Calendar calendar(long roomType,int year,int month,String email,JwtTokenProvider.Session session){
        actor(email,session);
        if(year<1||year>9999||month<1||month>12)throw invalid(Map.of("month","Tháng phải từ 1 đến 12, năm từ 1 đến 9999."));
        var type=repository.roomType(roomType,false);var rules=repository.list(roomType);var period=YearMonth.of(year,month);
        var nights=period.atDay(1).datesUntil(period.atEndOfMonth().plusDays(1))
            .map(day->SeasonalPriceRule.calculatePriceForNight(day,type.basePrice(),rules)).toList();
        return new Calendar(type,period,nights);
    }
    @Transactional public int expireDue(){
        var due=repository.lockDue(100);for(var rule:due)repository.expire(rule);return due.size();
    }
}
