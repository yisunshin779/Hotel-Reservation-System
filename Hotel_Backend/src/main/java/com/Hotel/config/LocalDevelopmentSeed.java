package com.Hotel.config;

import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Opt-in seed for isolated local databases. Existing accounts and inventory are preserved. */
@Component
@Profile("development")
@ConditionalOnProperty(name="hotel.dev.seed-enabled",havingValue="true")
public class LocalDevelopmentSeed implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final String password;
    public LocalDevelopmentSeed(JdbcTemplate jdbc,@org.springframework.beans.factory.annotation.Qualifier("passwordEncoder") PasswordEncoder passwords,
            @org.springframework.beans.factory.annotation.Value("${hotel.dev.demo-password:DemoHotel123}") String password) {
        this.jdbc=jdbc;this.passwords=passwords;this.password=password;
    }
    @Override @Transactional public void run(ApplicationArguments args) {
        String database=jdbc.queryForObject("SELECT current_database()",String.class);
        if (!java.util.Set.of("su_hotel_dev","su_hotel_local","su_hotel_dev_test").contains(database))
            throw new IllegalStateException("Demo seed is restricted to isolated su_hotel_dev / su_hotel_local databases.");
        if(password==null || !password.matches("(?=.*[A-Za-z])(?=.*[0-9])[A-Za-z0-9]{8,}"))
            throw new IllegalStateException("Development demo password must contain at least 8 letters/digits.");
        jdbc.execute("SELECT pg_advisory_xact_lock(hashtext('su-hotel-development-seed'))");
        for(String role:java.util.List.of("GUEST","RECEPTIONIST","MANAGER","ADMIN","HOUSEKEEPING"))
            jdbc.update("INSERT INTO hotel.roles(code,name) VALUES(?,?) ON CONFLICT(code) DO NOTHING",role,role);
        if (jdbc.queryForObject("SELECT count(*) FROM hotel.rooms",Long.class)==0) {
            if(jdbc.queryForObject("SELECT count(*) FROM hotel.branches",Long.class)>0)
                throw new IllegalStateException("Partial inventory exists. Seed skipped; inspect the database.");
            String[][] branches={{"Ha Noi Central","Ha Noi"},{"Da Nang Beach","Da Nang"},{"Sai Gon Riverside","TP.HCM"}};
            String[] names={"Standard","Deluxe","Suite"};
            for (var branch:branches) {
                long bid=jdbc.queryForObject("INSERT INTO hotel.branches(name,address,city) VALUES(?,?,?) RETURNING id",Long.class,branch[0],"Local development sample",branch[1]);
                for(int type=0;type<names.length;type++){
                    long tid=jdbc.queryForObject("INSERT INTO hotel.room_types(branch_id,name,capacity,base_price,description,amenities) VALUES(?,?,?,?,?,?) RETURNING id",
                        Long.class,bid,names[type],type+2,new java.math.BigDecimal(new String[]{"850000","1350000","2800000"}[type]),
                        "Sample inventory for local development","Wifi, Air conditioning");
                    for(int n=1;n<=6;n++)jdbc.update("INSERT INTO hotel.rooms(branch_id,room_type_id,room_number,floor) VALUES(?,?,?,?)",
                        bid,tid,((type+1)*100+n)+"",type+1);
                }
            }
        }
        Long branch=jdbc.queryForObject("SELECT min(id) FROM hotel.branches WHERE active AND deleted_at IS NULL",Long.class);
        if(branch==null)throw new IllegalStateException("No active branch is available for development staff.");
        for(String[] spec:new String[][]{{"khach@example.com","Guest demo","GUEST"},{"letan@example.com","Reception demo","RECEPTIONIST"},
                {"admin@example.com","Admin demo","ADMIN"},{"manager@example.com","Manager demo","MANAGER"},{"housekeeping@example.com","Housekeeping demo","HOUSEKEEPING"}}) {
            var existing=jdbc.query("SELECT a.id,r.code FROM hotel.account a LEFT JOIN hotel.account_user_links l ON l.account_id=a.id LEFT JOIN hotel.users u ON u.id=l.user_id LEFT JOIN hotel.roles r ON r.id=u.role_id WHERE lower(a.email)=?",
                (rs,n)->new String[]{rs.getString(1),rs.getString(2)},spec[0]);
            if(!existing.isEmpty()){
                if(!spec[2].equals(existing.get(0)[1]))throw new IllegalStateException("Existing demo identity has a different role: "+spec[0]);
                continue;
            }
            if(jdbc.queryForObject("SELECT count(*) FROM hotel.users WHERE lower(email)=?",Long.class,spec[0])>0)
                throw new IllegalStateException("Existing business identity requires review: "+spec[0]);
            UUID id=UUID.randomUUID();
            jdbc.update("INSERT INTO hotel.account(id,ho_ten,email,so_dien_thoai,mat_khau,auth_provider,vai_tro,trang_thai,token_version,thoi_gian_tao) VALUES(?,?,?,'0912345678',?,'LOCAL',?,'DA_KICH_HOAT',0,now())",
                id,spec[1],spec[0],passwords.encode(password),"ADMIN".equals(spec[2])?"ROLE_ADMIN":"ROLE_USER");
            long uid=jdbc.queryForObject("INSERT INTO hotel.users(email,full_name,phone,password_hash,role_id,branch_id,email_verified_at) SELECT ?,?,'0912345678','!linked-jwt-only!',id,?,now() FROM hotel.roles WHERE code=? RETURNING id",
                Long.class,spec[0],spec[1],java.util.Set.of("GUEST","ADMIN").contains(spec[2])?null:branch,spec[2]);
            jdbc.update("INSERT INTO hotel.account_user_links(account_id,user_id) VALUES(?,?)",id,uid);
            if("GUEST".equals(spec[2]))jdbc.update("INSERT INTO hotel.customers(user_id,full_name,email,phone) VALUES(?,?,?,'0912345678')",uid,spec[1],spec[0]);
        }
    }
}
