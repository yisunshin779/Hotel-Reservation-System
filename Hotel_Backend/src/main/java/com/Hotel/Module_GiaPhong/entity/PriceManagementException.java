package com.Hotel.Module_GiaPhong.entity;

import java.util.List;
import java.util.Map;

public class PriceManagementException extends RuntimeException {
    private final int status;
    private final String code;
    private final Map<String,String> errors;
    private final List<SeasonalPriceRule> conflicts;
    public PriceManagementException(int status,String code,String message,Map<String,String> errors,List<SeasonalPriceRule> conflicts){
        super(message);this.status=status;this.code=code;this.errors=Map.copyOf(errors);this.conflicts=List.copyOf(conflicts);
    }
    public int status(){return status;}
    public String code(){return code;}
    public Map<String,String> errors(){return errors;}
    public List<SeasonalPriceRule> conflicts(){return conflicts;}
}
