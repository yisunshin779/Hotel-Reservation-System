package com.Hotel.Module_BaoTri.entity;

import java.util.Map;
public class MaintenanceException extends RuntimeException {
    private final int status;
    private final String code;
    private final Map<String,Object> details;
    public MaintenanceException(int status,String code,String message,Map<String,Object> details){super(message);this.status=status;this.code=code;this.details=Map.copyOf(details);}
    public int status(){return status;}
    public String code(){return code;}
    public Map<String,Object> details(){return details;}
}
