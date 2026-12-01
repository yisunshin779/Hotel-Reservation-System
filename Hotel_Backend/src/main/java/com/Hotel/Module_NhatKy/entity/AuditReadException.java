package com.Hotel.Module_NhatKy.entity;
public class AuditReadException extends RuntimeException {
    private final int status;
    public AuditReadException(int status,String message){super(message);this.status=status;}
    public int status(){return status;}
}
