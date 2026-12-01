package com.Hotel.Module_KhuyenMai.entity;

import java.util.Map;

public class PromotionManagementException extends RuntimeException {
    private final int status;
    private final String code;
    private final Map<String,String> errors;
    public PromotionManagementException(int status,String code,String message,Map<String,String> errors){
        super(message);this.status=status;this.code=code;this.errors=Map.copyOf(errors);
    }
    public int status(){return status;}
    public String code(){return code;}
    public Map<String,String> errors(){return errors;}
}
