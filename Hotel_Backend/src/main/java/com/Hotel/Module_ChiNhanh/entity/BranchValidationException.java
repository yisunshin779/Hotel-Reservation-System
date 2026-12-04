package com.Hotel.Module_ChiNhanh.entity;

import java.util.Map;

public class BranchValidationException extends RuntimeException {
    private final int status;private final Map<String,String> errors;
    public BranchValidationException(int status,Map<String,String> errors){super("Thông tin chi nhánh không hợp lệ.");this.status=status;this.errors=Map.copyOf(errors);}
    public int status(){return status;}public Map<String,String> errors(){return errors;}
}
