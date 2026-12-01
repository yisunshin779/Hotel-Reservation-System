package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.RoomSearchCriteria;
import com.Hotel.Module_DatPhong.entity.RoomOffer;
import java.util.List;

public interface RoomSearchRepository {
    List<RoomOffer> search(RoomSearchCriteria criteria);
}
