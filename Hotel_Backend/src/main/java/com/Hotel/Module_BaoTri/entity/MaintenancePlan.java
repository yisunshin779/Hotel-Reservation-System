package com.Hotel.Module_BaoTri.entity;

import java.time.LocalDate;
import java.util.List;

public record MaintenancePlan(LocalDate startsOn,LocalDate endsOn,String reason) {
    public record Capacity(LocalDate date,int remaining) {}
    public LocalDate endExclusive(){return endsOn.plusDays(1);}
    public boolean effectiveOn(LocalDate day){return !day.isBefore(startsOn)&&!day.isAfter(endsOn);}
    public List<LocalDate> deficits(List<Capacity> inventory){return inventory.stream().filter(d->d.remaining()<1).map(Capacity::date).toList();}
    public boolean overlaps(MaintenancePeriod other){return other.active()&&!endsOn.isBefore(other.startsOn())&&!other.endsOn().isBefore(startsOn);}
}
