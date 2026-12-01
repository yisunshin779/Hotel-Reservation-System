package com.Hotel.Module_DatPhong.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Domain query values, independent of HTTP binding and DTOs. */
public record RoomSearchCriteria(LocalDate ngayNhan,LocalDate ngayTra,int soNguoiLon,int soTreEm,
        Integer soLuongPhong,Long chiNhanhId,Long maLoaiPhong,BigDecimal tongGiaToiThieu,
        BigDecimal tongGiaToiDa,List<String> tienNghi,String huongNhin) {}
