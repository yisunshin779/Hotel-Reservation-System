package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.time.LocalDate;

public interface RoomTypeDetailRepository {
    RoomTypeDetail.Metadata metadata(long type);
    RoomOffer quote(RoomTypeDetail.Metadata type,LocalDate from,LocalDate to,int quantity);
    RoomTypeDetail.Reviews reviews(long type,int page);
}
