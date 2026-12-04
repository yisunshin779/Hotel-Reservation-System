package com.Hotel.Module_TaiKhoan.repository;

import com.Hotel.Module_TaiKhoan.entity.ManagedAccount;
import java.util.List;

public interface ManagedAccountRepository {
    List<ManagedAccount> find(String role,String status,Long branch);
}
