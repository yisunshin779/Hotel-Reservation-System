package com.Hotel.Module_GiaPhong.repository;

import com.Hotel.Module_GiaPhong.entity.*;
import java.util.List;

public interface PriceRuleRepository {
    PriceRoomType roomType(long id,boolean exclusive);
    List<SeasonalPriceRule> list(long roomType);
    SeasonalPriceRule find(long roomType,long id,boolean lock);
    SeasonalPriceRule create(long roomType,PriceRuleData data,Long replacesRule,long actor,String ip);
    SeasonalPriceRule stop(SeasonalPriceRule before,long actor,String ip);
    void retireForReplacement(SeasonalPriceRule before,long actor,String ip);
    List<SeasonalPriceRule> lockDue(int limit);
    void expire(SeasonalPriceRule before);
}
