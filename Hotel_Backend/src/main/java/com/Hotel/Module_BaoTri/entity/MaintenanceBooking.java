package com.Hotel.Module_BaoTri.entity;
import java.time.LocalDate;
public record MaintenanceBooking(long id,String code,String status,LocalDate checkIn,LocalDate checkOut) {}
