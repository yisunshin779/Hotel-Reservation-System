package com.Hotel.Module_DatPhong.repository;

import com.Hotel.Module_DatPhong.entity.*;
import java.util.*;

public interface BookingPlacementRepository {
    record Customer(long id,long userId,BookingPlacement.Guest guest) {}
    record Replay(String kind,String hash,BookingPlacement.Receipt receipt) {}
    Customer customer(UUID account,int version,boolean lock);
    Optional<Replay> replay(long customer,UUID key);
    BookingPlacement.Receipt recordConfirmation(Customer customer,BookingPlacement.Request request,UUID key,String hash,BookingPlacement.Receipt receipt);
}