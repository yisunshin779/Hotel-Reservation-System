package com.Hotel.Module_Phong.entity;

import java.util.Map;

public class RoomCatalogueException extends RuntimeException {
    private final int status;private final String code;private final Map<String,?> details;
    public RoomCatalogueException(int status,String code,String message,Map<String,?> details){super(message);this.status=status;this.code=code;this.details=Map.copyOf(details);}
    public int status(){return status;}public String code(){return code;}public Map<String,?> details(){return details;}
}
