package com.Hotel.Module_DatPhong.controller;

import com.Hotel.Module_DatPhong.entity.RoomTypeDetail;
import com.Hotel.Module_DatPhong.service.RoomTypeDetailService;
import java.time.LocalDate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/room-types")
@ConditionalOnProperty(name="hotel.booking.canonical-enabled",havingValue="true")
public class RoomTypeDetailController {
    private final RoomTypeDetailService service;
    public RoomTypeDetailController(RoomTypeDetailService service){this.service=service;}
    @GetMapping("/{reference}")
    public RoomTypeDetail detail(@PathVariable String reference,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE)LocalDate ngayNhan,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE)LocalDate ngayTra,
            @RequestParam(defaultValue="1")int soNguoiLon,@RequestParam(defaultValue="0")int soTreEm,
            @RequestParam(required=false)Integer soLuongPhong,@RequestParam(defaultValue="1")int reviewPage){
        return service.detail(reference,ngayNhan,ngayTra,soNguoiLon,soTreEm,soLuongPhong,reviewPage);
    }
}
