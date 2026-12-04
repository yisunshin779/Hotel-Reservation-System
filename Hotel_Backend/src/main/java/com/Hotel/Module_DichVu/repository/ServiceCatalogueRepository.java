package com.Hotel.Module_DichVu.repository;

import com.Hotel.Module_DichVu.entity.ServiceOffering;
import java.math.BigDecimal;
import java.util.List;

public interface ServiceCatalogueRepository {
    void requireBranch(long branch);
    List<ServiceOffering> list(long branch,String category);
    ServiceOffering find(long id,boolean lock);
    ServiceOffering create(long branch,String name,String category,String unit,BigDecimal price,long actor);
    ServiceOffering price(ServiceOffering before,BigDecimal price,long actor);
    ServiceOffering stop(ServiceOffering before,long actor);
    boolean used(long id);
    void delete(ServiceOffering before,long actor);
}
