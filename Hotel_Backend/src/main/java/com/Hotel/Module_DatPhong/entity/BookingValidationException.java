package com.Hotel.Module_DatPhong.entity;

import java.util.Map;

public class BookingValidationException extends RuntimeException {
    private final Map<String,String> errors;
    public BookingValidationException(Map<String,String> errors){super("Thông tin người ở không hợp lệ.");this.errors=Map.copyOf(errors);}
    public Map<String,String> errors(){return errors;}
}
