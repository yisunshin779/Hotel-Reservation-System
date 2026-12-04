package com.Hotel.Module_DichVu.entity;

import java.util.Map;

public class CatalogueValidationException extends RuntimeException {
    private final int status;private final Map<String,String> errors;
    public CatalogueValidationException(int status,Map<String,String> errors){super("Thông tin dịch vụ không hợp lệ.");this.status=status;this.errors=Map.copyOf(errors);}
    public int status(){return status;}public Map<String,String> errors(){return errors;}
}
