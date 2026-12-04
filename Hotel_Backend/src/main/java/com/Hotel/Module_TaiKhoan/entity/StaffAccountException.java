package com.Hotel.Module_TaiKhoan.entity;

/** Business validation must survive persistence exception translation. */
public class StaffAccountException extends RuntimeException {
    private final String field;
    public StaffAccountException(String field,String message){super(message);this.field=field;}
    public String field(){return field;}
}
