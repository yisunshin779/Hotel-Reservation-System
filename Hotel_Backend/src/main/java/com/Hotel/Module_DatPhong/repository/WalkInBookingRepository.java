package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.WalkInBooking.*;
import java.util.*;

public interface WalkInBookingRepository {
    Optional<Replay> lockAndReplay(long actor,UUID key);
    void complete(long actor,long branch,UUID key,String fingerprint,Receipt receipt);
}
